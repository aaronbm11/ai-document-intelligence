package com.docintel.extraction.adapter.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RefusalStopDetails;
import com.anthropic.models.messages.StopReason;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.internal.RawExtractionNormalizer;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.path.NodePath;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Adaptador de {@link DocumentExtractor} con Claude (Anthropic), sobre el SDK oficial y la Messages API sin streaming.
 *
 * <p>Por cada extracción hace una sola petición (más los reintentos del SDK) con el prompt versionado del tipo como
 * {@code system}, el texto delimitado del documento como único mensaje de usuario y salida estructurada con el esquema
 * derivado del tipo. Valida la respuesta contra ese esquema, la normaliza con {@link RawExtractionNormalizer} y le
 * añade los metadatos de la llamada. Los fallos se lanzan como {@link ExtractionFailedException}; ninguna excepción ni
 * tipo del SDK sale de esta clase. Los logs y mensajes nunca llevan la clave, el texto del documento ni valores
 * extraídos.
 */
public final class ClaudeDocumentExtractor implements DocumentExtractor, AutoCloseable {

    /** Proveedor registrado en los metadatos. */
    static final String PROVIDER = "anthropic";
    /** Longitud máxima de los mensajes de error externos (de la API o del SDK) en mensajes y logs. */
    static final int MAX_EXTERNAL_MESSAGE = 300;
    /** Cabecera con la que se envía la clave. */
    private static final String API_KEY_HEADER = "X-Api-Key";
    /** Máximo de rutas incumplidas que se citan en el mensaje de una respuesta no conforme. */
    private static final int MAX_PATHS_IN_MESSAGE = 20;
    /** Ruta de la raíz de la respuesta en los mensajes. */
    private static final String ROOT = "<raíz>";
    /** Segmento de ruta que sustituye a una clave de la respuesta que no es una propiedad del esquema. */
    static final String UNKNOWN_PROPERTY = "<propiedad no admitida>";

    private static final Logger LOG = LoggerFactory.getLogger(ClaudeDocumentExtractor.class);
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    /** Crea el cliente del SDK a partir de la configuración; se sustituye en los tests. */
    @FunctionalInterface
    interface ClientFactory {
        AnthropicClient create(ClaudeProperties properties);
    }

    /** Lo que se necesita por tipo de documento: prompt, esquema para la API y validador del mismo esquema. */
    private record TypeSetup(PromptCatalog.Prompt prompt, JsonOutputFormat.Schema apiSchema, Schema validator,
            Set<String> propertyNames) {}

    /** Datos leídos de la respuesta del SDK, ya sin tipos del SDK. */
    private record ReadMessage(
            String model, long inputTokens, long outputTokens, String stopReason, String refusalCategory,
            List<String> texts) {}

    private final ClaudeProperties properties;
    private final LongSupplier nanoTime;
    private final AnthropicClient client;
    private final Map<DocumentType, TypeSetup> setups;
    private final CostEstimator costEstimator;
    private final RawExtractionNormalizer normalizer = new RawExtractionNormalizer();

    /**
     * Crea el extractor y, si hay clave, el cliente del SDK.
     *
     * @throws IllegalArgumentException si no existe el prompt de la versión configurada
     * @throws IllegalStateException si no se puede crear el cliente del SDK (sin causa)
     */
    public ClaudeDocumentExtractor(ClaudeProperties properties) {
        this(properties, System::nanoTime, ClaudeDocumentExtractor::createClient);
    }

    ClaudeDocumentExtractor(ClaudeProperties properties, LongSupplier nanoTime, ClientFactory clientFactory) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        Objects.requireNonNull(clientFactory, "clientFactory");
        Map<DocumentType, TypeSetup> byType = new EnumMap<>(DocumentType.class);
        byType.put(DocumentType.INVOICE, setup(DocumentType.INVOICE, properties.invoicePromptVersion()));
        byType.put(DocumentType.DELIVERY_NOTE,
                setup(DocumentType.DELIVERY_NOTE, properties.deliveryNotePromptVersion()));
        this.setups = byType;
        this.costEstimator = new CostEstimator(properties);
        this.client = properties.hasApiKey() ? newClient(clientFactory, properties) : null;
    }

    /**
     * Fábrica real: cliente OkHttp del SDK con la clave, la URL base, el tiempo máximo y los reintentos configurados.
     * La clave va en la cabecera {@code x-api-key}, como pide la spec: el SDK 3.x la enviaría por defecto como
     * {@code Authorization: Bearer} y solo omite esa cabecera si la petición ya trae {@code X-Api-Key}.
     */
    static AnthropicClient createClient(ClaudeProperties properties) {
        return AnthropicOkHttpClient.builder()
                .apiKey(properties.apiKey())
                .putHeader(API_KEY_HEADER, properties.apiKey())
                .baseUrl(properties.baseUrl())
                .timeout(properties.timeout())
                .maxRetries(properties.maxRetries())
                .build();
    }

    private static AnthropicClient newClient(ClientFactory factory, ClaudeProperties properties) {
        try {
            return Objects.requireNonNull(factory.create(properties), "la fábrica devolvió un cliente nulo");
        } catch (RuntimeException e) {
            LOG.warn("No se pudo crear el cliente de Anthropic: {}: {}",
                    e.getClass().getName(), truncate(ClaudeErrorMapper.mask(e.getMessage(), properties.apiKey())));
            throw new IllegalStateException("No se pudo crear el cliente de Anthropic ("
                    + e.getClass().getSimpleName() + "); revisa la configuración docintel.extraction.claude");
        }
    }

    private static TypeSetup setup(DocumentType type, String promptVersion) {
        PromptCatalog.Prompt prompt = PromptCatalog.load(type, promptVersion);
        ObjectNode schema = ClaudeOutputSchema.derive(type);
        return new TypeSetup(prompt, toApiSchema(schema), REGISTRY.getSchema(schema), propertyNames(schema));
    }

    /** Convierte el esquema (Jackson 3) a tipos Java simples y de ahí al tipo del SDK. */
    @SuppressWarnings("unchecked")
    private static JsonOutputFormat.Schema toApiSchema(ObjectNode schema) {
        Map<String, Object> plain = MAPPER.treeToValue(schema, LinkedHashMap.class);
        JsonOutputFormat.Schema.Builder builder = JsonOutputFormat.Schema.builder();
        plain.forEach((keyword, value) -> builder.putAdditionalProperty(keyword, JsonValue.from(value)));
        return builder.build();
    }

    private static OutputConfig.Effort apiEffort(ClaudeProperties.Effort effort) {
        return switch (effort) {
            case LOW -> OutputConfig.Effort.LOW;
            case MEDIUM -> OutputConfig.Effort.MEDIUM;
            case HIGH -> OutputConfig.Effort.HIGH;
        };
    }

    @Override
    public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
        DocumentExtractor.checkRequest(type, pageTexts);
        if (client == null) {
            throw fail(type, ExtractionFailureReason.NOT_CONFIGURED,
                    "El extractor de Claude no está configurado: falta la variable de entorno ANTHROPIC_API_KEY",
                    null);
        }
        TypeSetup setup = setups.get(type);
        MessageCreateParams params = MessageCreateParams.builder()
                .model(properties.model())
                .maxTokens(properties.maxTokens())
                .system(setup.prompt().text())
                .addUserMessage(DocumentRenderer.render(pageTexts))
                .outputConfig(OutputConfig.builder()
                        .format(JsonOutputFormat.builder().schema(setup.apiSchema()).build())
                        .effort(apiEffort(properties.effort()))
                        .build())
                .build();

        long start = nanoTime.getAsLong();
        Message message;
        try {
            message = client.messages().create(params);
        } catch (RuntimeException e) {
            throw sdkFailure(type, ClaudeErrorMapper.map(e, properties.apiKey()));
        }
        long latencyMillis = Math.max(0, (nanoTime.getAsLong() - start) / 1_000_000);

        ReadMessage read;
        try {
            read = read(message);
        } catch (RuntimeException e) {
            throw sdkFailure(type, ClaudeErrorMapper.unreadableBody(e, properties.apiKey()));
        }
        ExtractionMetadata metadata = metadata(read, setup.prompt().version(), latencyMillis);
        ExtractionResult result = interpret(type, read, setup, metadata).withMetadata(metadata);
        LOG.info("Extracción {} completada: modelo={}, prompt={}, tokens de entrada={}, tokens de salida={},"
                        + " latencia={} ms, coste estimado={} USD",
                type, metadata.model(), metadata.promptVersion(), metadata.inputTokens(), metadata.outputTokens(),
                metadata.latencyMillis(), metadata.estimatedCostUsd());
        return result;
    }

    /** Lee los campos del mensaje; el SDK los interpreta de forma perezosa y puede fallar aquí. */
    private static ReadMessage read(Message message) {
        List<String> texts = new ArrayList<>();
        for (ContentBlock block : message.content()) {
            if (block.isText()) {
                texts.add(block.asText().text());
            }
            // Los bloques thinking y redacted_thinking (y cualquier otro) se ignoran.
        }
        String category = message.stopDetails()
                .flatMap(RefusalStopDetails::category)
                .map(RefusalStopDetails.Category::asString)
                .orElse(null);
        return new ReadMessage(
                message.model().asString(),
                message.usage().inputTokens(),
                message.usage().outputTokens(),
                message.stopReason().map(StopReason::asString).orElse(null),
                category,
                List.copyOf(texts));
    }

    private ExtractionMetadata metadata(ReadMessage read, String promptVersion, long latencyMillis) {
        String model = read.model() == null || read.model().isBlank() ? properties.model() : read.model();
        BigDecimal cost = costEstimator.estimate(read.inputTokens(), read.outputTokens());
        if (cost == null) {
            LOG.warn("No hay precio configurado para el modelo {}: el coste estimado queda vacío", properties.model());
        }
        return new ExtractionMetadata(PROVIDER, model, promptVersion, read.inputTokens(), read.outputTokens(),
                latencyMillis, cost);
    }

    /** Aplica, en orden, las reglas de interpretación de la respuesta. */
    private ExtractionResult interpret(DocumentType type, ReadMessage read, TypeSetup setup,
            ExtractionMetadata metadata) {
        String stopReason = read.stopReason();
        if ("max_tokens".equals(stopReason)) {
            throw fail(type, ExtractionFailureReason.TRUNCATED, "La respuesta de Claude se cortó al alcanzar"
                    + " max_tokens (" + properties.maxTokens() + ")", metadata);
        }
        if ("refusal".equals(stopReason)) {
            String detail = read.refusalCategory() == null ? "sin categoría"
                    : "categoría " + truncate(read.refusalCategory());
            throw fail(type, ExtractionFailureReason.REFUSED, "Claude rechazó la petición (" + detail + ")",
                    metadata);
        }
        if (!"end_turn".equals(stopReason)) {
            throw fail(type, ExtractionFailureReason.INVALID_RESPONSE, "Motivo de parada inesperado: "
                    + (stopReason == null ? "ausente" : truncate(stopReason)), metadata);
        }
        String text = String.join("", read.texts());
        if (text.isBlank()) {
            throw fail(type, ExtractionFailureReason.EMPTY_RESPONSE, "La respuesta de Claude no trae texto",
                    metadata);
        }
        JsonNode json;
        try {
            json = MAPPER.readTree(text);
        } catch (JacksonException e) {
            throw fail(type, ExtractionFailureReason.INVALID_RESPONSE, "El texto de la respuesta no es JSON",
                    metadata);
        }
        List<Error> errors = setup.validator().validate(json);
        if (!errors.isEmpty()) {
            throw fail(type, ExtractionFailureReason.INVALID_RESPONSE,
                    "La respuesta no cumple el esquema de salida en: " + paths(errors, setup.propertyNames()),
                    metadata);
        }
        return normalizer.normalize(type, json);
    }

    /**
     * Rutas de los errores de validación (nunca sus mensajes, que pueden incluir valores). En los errores
     * {@code required} se añade la propiedad que falta. Los segmentos que no son nombres de propiedad del esquema (claves
     * inventadas por la respuesta) se sustituyen por {@value #UNKNOWN_PROPERTY}, para no copiar texto de la respuesta.
     */
    private static String paths(List<Error> errors, Set<String> propertyNames) {
        TreeSet<String> paths = new TreeSet<>();
        for (Error error : errors) {
            String path = path(error.getInstanceLocation(), propertyNames);
            String property = error.getProperty();
            if (property != null && ("required".equals(error.getKeyword())
                    || "additionalProperties".equals(error.getKeyword()))) {
                String name = segment(property, propertyNames);
                path = path.equals(ROOT) ? name : path + "." + name;
                if ("required".equals(error.getKeyword())) {
                    path += " (falta)";
                }
            }
            paths.add(path);
        }
        List<String> listed = paths.stream().limit(MAX_PATHS_IN_MESSAGE).toList();
        String joined = String.join(", ", listed);
        return paths.size() > listed.size() ? joined + " (y " + (paths.size() - listed.size()) + " más)" : joined;
    }

    private static String path(NodePath location, Set<String> propertyNames) {
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < location.getNameCount(); i++) {
            Object element = location.getElement(i);
            if (element instanceof Integer index) {
                path.append('[').append(index).append(']');
            } else {
                path.append(path.isEmpty() ? "" : ".").append(segment(String.valueOf(element), propertyNames));
            }
        }
        return path.isEmpty() ? ROOT : path.toString();
    }

    private static String segment(String name, Set<String> propertyNames) {
        return propertyNames.contains(name) ? name : UNKNOWN_PROPERTY;
    }

    /** Nombres de todas las propiedades declaradas en el esquema (dentro de {@code properties}, en cualquier nivel). */
    private static Set<String> propertyNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        collectPropertyNames(node, names);
        return Set.copyOf(names);
    }

    private static void collectPropertyNames(JsonNode node, Set<String> names) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                if (entry.getKey().equals("properties") && entry.getValue().isObject()) {
                    names.addAll(entry.getValue().propertyNames());
                }
                collectPropertyNames(entry.getValue(), names);
            }
        } else if (node.isArray()) {
            node.forEach(child -> collectPropertyNames(child, names));
        }
    }

    /** Fallo sin causa ni metadatos a partir de una excepción del SDK ya traducida; el log añade su tipo y mensaje. */
    private static ExtractionFailedException sdkFailure(DocumentType type, ClaudeErrorMapper.Failure failure) {
        ExtractionFailedException exception =
                new ExtractionFailedException(failure.reason(), failure.message(), null);
        LOG.warn("Extracción {} fallida: motivo={}, {} | excepción del SDK: {}: {}",
                type, failure.reason(), failure.message(), failure.sdkType(), failure.sdkMessage());
        return exception;
    }

    private static ExtractionFailedException fail(DocumentType type, ExtractionFailureReason reason, String message,
            ExtractionMetadata metadata) {
        LOG.warn("Extracción {} fallida: motivo={}, {}", type, reason, message);
        return new ExtractionFailedException(reason, message, metadata);
    }

    /** Recorta a {@value #MAX_EXTERNAL_MESSAGE} caracteres; {@code null} queda como cadena vacía. */
    static String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_EXTERNAL_MESSAGE ? text : text.substring(0, MAX_EXTERNAL_MESSAGE);
    }

    @Override
    public void close() {
        if (client != null) {
            try {
                client.close();
            } catch (RuntimeException e) {
                LOG.warn("Error al cerrar el cliente de Anthropic: {}: {}",
                        e.getClass().getName(), truncate(ClaudeErrorMapper.mask(e.getMessage(), properties.apiKey())));
            }
        }
    }
}
