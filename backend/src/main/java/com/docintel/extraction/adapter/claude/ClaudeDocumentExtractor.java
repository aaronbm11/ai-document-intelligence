package com.docintel.extraction.adapter.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.MessageCreateParams;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.internal.RawExtractionNormalizer;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * Adaptador de {@link DocumentExtractor} con Claude (Anthropic), sobre el SDK oficial y la Messages API sin streaming.
 *
 * <p>Por cada extracción hace una sola petición (más los reintentos del SDK) con el prompt versionado del tipo como
 * {@code system}, el texto delimitado del documento como único mensaje de usuario y salida estructurada con el esquema
 * derivado del tipo. Valida la respuesta contra ese esquema, la normaliza con {@link RawExtractionNormalizer} y le
 * añade los metadatos de la llamada. Los fallos se lanzan como {@link ExtractionFailedException}; ninguna excepción ni
 * tipo del SDK sale de esta clase. Los logs y mensajes nunca llevan la clave, el texto del documento ni valores
 * extraídos. La llamada y las reglas comunes de interpretación las comparte con el clasificador en
 * {@link ClaudeMessageCaller}.
 */
public final class ClaudeDocumentExtractor implements DocumentExtractor, AutoCloseable {

    /** Proveedor registrado en los metadatos. */
    static final String PROVIDER = ClaudeMessageCaller.PROVIDER;
    /** Cabecera con la que se envía la clave. */
    private static final String API_KEY_HEADER = "X-Api-Key";
    /** Segmento de ruta que sustituye a una clave de la respuesta que no es una propiedad del esquema. */
    static final String UNKNOWN_PROPERTY = ClaudeMessageCaller.UNKNOWN_PROPERTY;

    private static final Logger LOG = LoggerFactory.getLogger(ClaudeDocumentExtractor.class);

    /** Crea el cliente del SDK a partir de la configuración; se sustituye en los tests. */
    @FunctionalInterface
    interface ClientFactory {
        AnthropicClient create(ClaudeProperties properties);
    }

    /** Lo que se necesita por tipo de documento: prompt y esquema de salida preparado. */
    private record TypeSetup(PromptCatalog.Prompt prompt, ClaudeMessageCaller.OutputSchema schema) {}

    private final ClaudeProperties properties;
    private final Map<DocumentType, TypeSetup> setups;
    private final CostEstimator costEstimator;
    private final ClaudeMessageCaller caller;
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
        Objects.requireNonNull(nanoTime, "nanoTime");
        Objects.requireNonNull(clientFactory, "clientFactory");
        Map<DocumentType, TypeSetup> byType = new EnumMap<>(DocumentType.class);
        byType.put(DocumentType.INVOICE, setup(DocumentType.INVOICE, properties.invoicePromptVersion()));
        byType.put(DocumentType.DELIVERY_NOTE,
                setup(DocumentType.DELIVERY_NOTE, properties.deliveryNotePromptVersion()));
        this.setups = byType;
        this.costEstimator = new CostEstimator(properties.pricing(), properties.model());
        this.caller = new ClaudeMessageCaller(properties, nanoTime, clientFactory, LOG);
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

    private static TypeSetup setup(DocumentType type, String promptVersion) {
        return new TypeSetup(PromptCatalog.load(type, promptVersion),
                ClaudeMessageCaller.OutputSchema.of(ClaudeOutputSchema.derive(type)));
    }

    /** El modelo configurado para extraer; no necesita la clave. */
    @Override
    public Optional<LlmModel> model() {
        return Optional.of(new LlmModel(PROVIDER, properties.model()));
    }

    @Override
    public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
        DocumentExtractor.checkRequest(type, pageTexts);
        String label = "Extracción " + type;
        if (!caller.configured()) {
            throw caller.fail(label, ExtractionFailureReason.NOT_CONFIGURED,
                    "El extractor de Claude no está configurado: falta la variable de entorno ANTHROPIC_API_KEY",
                    null);
        }
        TypeSetup setup = setups.get(type);
        MessageCreateParams params = MessageCreateParams.builder()
                .model(properties.model())
                .maxTokens(properties.maxTokens())
                .system(setup.prompt().text())
                .addUserMessage(DocumentRenderer.render(pageTexts))
                .outputConfig(ClaudeMessageCaller.outputConfig(setup.schema(), properties.effort()))
                .build();

        ClaudeMessageCaller.Response response = caller.send(params, label);
        ExtractionMetadata metadata =
                caller.metadata(response, properties.model(), setup.prompt().version(), costEstimator);
        JsonNode json = caller.interpret(response, setup.schema(), properties.maxTokens(), metadata, label);
        ExtractionResult result = normalizer.normalize(type, json).withMetadata(metadata);
        LOG.info("Extracción {} completada: modelo={}, prompt={}, tokens de entrada={}, tokens de salida={},"
                        + " latencia={} ms, coste estimado={} USD",
                type, metadata.model(), metadata.promptVersion(), metadata.inputTokens(), metadata.outputTokens(),
                metadata.latencyMillis(), metadata.estimatedCostUsd());
        return result;
    }

    @Override
    public void close() {
        caller.close();
    }
}
