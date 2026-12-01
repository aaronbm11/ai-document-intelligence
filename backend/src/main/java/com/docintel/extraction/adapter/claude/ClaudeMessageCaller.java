package com.docintel.extraction.adapter.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RefusalStopDetails;
import com.anthropic.models.messages.StopReason;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.path.NodePath;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Código común de los adaptadores de Claude (extractor y clasificador): crea el cliente del SDK, hace la llamada a la
 * Messages API, lee el mensaje sin dejar salir tipos del SDK, aplica las reglas comunes de interpretación (motivo de
 * parada, texto vacío, JSON y esquema) y construye los metadatos. Los fallos se lanzan como
 * {@link ExtractionFailedException} y se registran con el logger y la etiqueta del adaptador que lo usa. Los logs y
 * mensajes nunca llevan la clave, el texto del documento ni valores de la respuesta.
 */
final class ClaudeMessageCaller implements AutoCloseable {

    /** Proveedor registrado en los metadatos. */
    static final String PROVIDER = "anthropic";
    /** Longitud máxima de los mensajes de error externos (de la API o del SDK) en mensajes y logs. */
    static final int MAX_EXTERNAL_MESSAGE = 300;
    /** Segmento de ruta que sustituye a una clave de la respuesta que no es una propiedad del esquema. */
    static final String UNKNOWN_PROPERTY = "<propiedad no admitida>";
    /** Máximo de rutas incumplidas que se citan en el mensaje de una respuesta no conforme. */
    private static final int MAX_PATHS_IN_MESSAGE = 20;
    /** Ruta de la raíz de la respuesta en los mensajes. */
    private static final String ROOT = "<raíz>";

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    /** Esquema de salida preparado: el tipo del SDK para la API, su validador y los nombres de propiedad. */
    record OutputSchema(JsonOutputFormat.Schema apiSchema, Schema validator, Set<String> propertyNames) {

        static OutputSchema of(ObjectNode schema) {
            return new OutputSchema(toApiSchema(schema), REGISTRY.getSchema(schema),
                    ClaudeMessageCaller.propertyNames(schema));
        }
    }

    /** Datos leídos de la respuesta del SDK, ya sin tipos del SDK, y la latencia de la llamada. */
    record Response(
            String model, long inputTokens, long outputTokens, String stopReason, String refusalCategory,
            List<String> texts, long latencyMillis) {}

    private final ClaudeProperties properties;
    private final LongSupplier nanoTime;
    private final Logger log;
    private final AnthropicClient client;

    /**
     * Crea el cliente del SDK solo si hay clave.
     *
     * @throws IllegalStateException si la fábrica falla (sin causa)
     */
    ClaudeMessageCaller(ClaudeProperties properties, LongSupplier nanoTime,
            ClaudeDocumentExtractor.ClientFactory clientFactory, Logger log) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        this.log = Objects.requireNonNull(log, "log");
        Objects.requireNonNull(clientFactory, "clientFactory");
        this.client = properties.hasApiKey() ? newClient(clientFactory) : null;
    }

    private AnthropicClient newClient(ClaudeDocumentExtractor.ClientFactory factory) {
        try {
            return Objects.requireNonNull(factory.create(properties), "la fábrica devolvió un cliente nulo");
        } catch (RuntimeException e) {
            log.warn("No se pudo crear el cliente de Anthropic: {}: {}",
                    e.getClass().getName(), truncate(ClaudeErrorMapper.mask(e.getMessage(), properties.apiKey())));
            throw new IllegalStateException("No se pudo crear el cliente de Anthropic ("
                    + e.getClass().getSimpleName() + "); revisa la configuración docintel.extraction.claude");
        }
    }

    /** {@code true} si hay clave y, por tanto, cliente. */
    boolean configured() {
        return client != null;
    }

    /** Configuración de salida: formato {@code json_schema} con el esquema dado y el nivel de esfuerzo. */
    static OutputConfig outputConfig(OutputSchema schema, ClaudeProperties.Effort effort) {
        return OutputConfig.builder()
                .format(JsonOutputFormat.builder().schema(schema.apiSchema()).build())
                .effort(apiEffort(effort))
                .build();
    }

    /**
     * Envía la petición y lee la respuesta. Los errores del SDK se traducen con {@link ClaudeErrorMapper}, sin
     * metadatos ni causa.
     *
     * @param label etiqueta de los logs (por ejemplo {@code "Extracción INVOICE"} o {@code "Clasificación"})
     */
    Response send(MessageCreateParams params, String label) {
        if (client == null) {
            throw new IllegalStateException("no hay cliente: comprueba configured() antes de llamar");
        }
        long start = nanoTime.getAsLong();
        Message message;
        try {
            message = client.messages().create(params);
        } catch (RuntimeException e) {
            throw sdkFailure(label, ClaudeErrorMapper.map(e, properties.apiKey()));
        }
        long latencyMillis = Math.max(0, (nanoTime.getAsLong() - start) / 1_000_000);
        try {
            return read(message, latencyMillis);
        } catch (RuntimeException e) {
            throw sdkFailure(label, ClaudeErrorMapper.unreadableBody(e, properties.apiKey()));
        }
    }

    /** Lee los campos del mensaje; el SDK los interpreta de forma perezosa y puede fallar aquí. */
    private static Response read(Message message, long latencyMillis) {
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
        return new Response(
                message.model().asString(),
                message.usage().inputTokens(),
                message.usage().outputTokens(),
                message.stopReason().map(StopReason::asString).orElse(null),
                category,
                List.copyOf(texts),
                latencyMillis);
    }

    /**
     * Metadatos de la llamada: el modelo de la respuesta (o el configurado si viene en blanco) y el coste con los
     * precios del modelo configurado.
     */
    ExtractionMetadata metadata(Response response, String configuredModel, String promptVersion,
            CostEstimator costEstimator) {
        String model = response.model() == null || response.model().isBlank() ? configuredModel : response.model();
        BigDecimal cost = costEstimator.estimate(response.inputTokens(), response.outputTokens());
        if (cost == null) {
            log.warn("No hay precio configurado para el modelo {}: el coste estimado queda vacío", configuredModel);
        }
        return new ExtractionMetadata(PROVIDER, model, promptVersion, response.inputTokens(), response.outputTokens(),
                response.latencyMillis(), cost);
    }

    /**
     * Reglas comunes de interpretación, en orden: {@code max_tokens} → {@code TRUNCATED}; {@code refusal} →
     * {@code REFUSED}; otro motivo distinto de {@code end_turn} → {@code INVALID_RESPONSE}; sin texto →
     * {@code EMPTY_RESPONSE}; texto que no es JSON → {@code INVALID_RESPONSE}; JSON que no cumple el esquema →
     * {@code INVALID_RESPONSE}. Todos los fallos llevan los metadatos.
     *
     * @return el JSON de la respuesta, conforme al esquema
     */
    JsonNode interpret(Response response, OutputSchema schema, int maxTokens, ExtractionMetadata metadata,
            String label) {
        String stopReason = response.stopReason();
        if ("max_tokens".equals(stopReason)) {
            throw fail(label, ExtractionFailureReason.TRUNCATED, "La respuesta de Claude se cortó al alcanzar"
                    + " max_tokens (" + maxTokens + ")", metadata);
        }
        if ("refusal".equals(stopReason)) {
            String detail = response.refusalCategory() == null ? "sin categoría"
                    : "categoría " + truncate(response.refusalCategory());
            throw fail(label, ExtractionFailureReason.REFUSED, "Claude rechazó la petición (" + detail + ")",
                    metadata);
        }
        if (!"end_turn".equals(stopReason)) {
            throw fail(label, ExtractionFailureReason.INVALID_RESPONSE, "Motivo de parada inesperado: "
                    + (stopReason == null ? "ausente" : truncate(stopReason)), metadata);
        }
        String text = String.join("", response.texts());
        if (text.isBlank()) {
            throw fail(label, ExtractionFailureReason.EMPTY_RESPONSE, "La respuesta de Claude no trae texto",
                    metadata);
        }
        JsonNode json;
        try {
            json = MAPPER.readTree(text);
        } catch (JacksonException e) {
            throw fail(label, ExtractionFailureReason.INVALID_RESPONSE, "El texto de la respuesta no es JSON",
                    metadata);
        }
        List<Error> errors = schema.validator().validate(json);
        if (!errors.isEmpty()) {
            throw fail(label, ExtractionFailureReason.INVALID_RESPONSE,
                    "La respuesta no cumple el esquema de salida en: " + paths(errors, schema.propertyNames()),
                    metadata);
        }
        return json;
    }

    /** Registra el fallo con la etiqueta y devuelve la excepción (con los metadatos, que pueden ser nulos). */
    ExtractionFailedException fail(String label, ExtractionFailureReason reason, String message,
            ExtractionMetadata metadata) {
        log.warn("{} fallida: motivo={}, {}", label, reason, message);
        return new ExtractionFailedException(reason, message, metadata);
    }

    /** Fallo sin causa ni metadatos a partir de una excepción del SDK ya traducida; el log añade su tipo y mensaje. */
    private ExtractionFailedException sdkFailure(String label, ClaudeErrorMapper.Failure failure) {
        ExtractionFailedException exception =
                new ExtractionFailedException(failure.reason(), failure.message(), null);
        log.warn("{} fallida: motivo={}, {} | excepción del SDK: {}: {}",
                label, failure.reason(), failure.message(), failure.sdkType(), failure.sdkMessage());
        return exception;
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
                log.warn("Error al cerrar el cliente de Anthropic: {}: {}",
                        e.getClass().getName(), truncate(ClaudeErrorMapper.mask(e.getMessage(), properties.apiKey())));
            }
        }
    }
}
