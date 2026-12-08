package com.docintel.extraction.adapter.claude;

import com.anthropic.models.messages.MessageCreateParams;
import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.ClassifierOutput;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.LlmModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * Adaptador de {@link DocumentClassifier} con Claude (Anthropic), sobre el SDK oficial y la Messages API sin streaming.
 *
 * <p>Por cada clasificación hace una sola petición (más los reintentos del SDK) con el prompt versionado de
 * clasificación como {@code system}, el texto delimitado del documento como único mensaje de usuario y salida
 * estructurada con el esquema de clasificación. Usa el modelo, {@code max_tokens}, {@code effort} y versión de prompt
 * de {@link ClaudeClassificationProperties}; la clave, la URL base, el tiempo máximo, los reintentos y los precios son
 * los de {@link ClaudeProperties}. Interpreta la respuesta con las mismas reglas que el extractor
 * ({@link ClaudeMessageCaller}) y además rechaza con {@code INVALID_RESPONSE} una lista de candidatos vacía o con
 * duplicados y un motivo en blanco. Los fallos se lanzan como {@link ExtractionFailedException}; ninguna excepción ni
 * tipo del SDK sale de esta clase. Los logs y mensajes nunca llevan la clave, el texto del documento ni el motivo de la
 * clasificación.
 */
public final class ClaudeDocumentClassifier implements DocumentClassifier, AutoCloseable {

    /** Etiqueta de los logs. */
    private static final String LABEL = "Clasificación";

    private static final Logger LOG = LoggerFactory.getLogger(ClaudeDocumentClassifier.class);

    private final ClaudeProperties properties;
    private final ClaudeClassificationProperties classification;
    private final PromptCatalog.Prompt prompt;
    private final ClaudeMessageCaller.OutputSchema schema;
    private final CostEstimator costEstimator;
    private final ClaudeMessageCaller caller;

    /**
     * Crea el clasificador y, si hay clave, el cliente del SDK.
     *
     * @throws IllegalArgumentException si no existe el prompt de clasificación de la versión configurada
     * @throws IllegalStateException si no se puede crear el cliente del SDK (sin causa)
     */
    public ClaudeDocumentClassifier(ClaudeProperties properties, ClaudeClassificationProperties classification) {
        this(properties, classification, System::nanoTime, ClaudeDocumentExtractor::createClient);
    }

    ClaudeDocumentClassifier(ClaudeProperties properties, ClaudeClassificationProperties classification,
            LongSupplier nanoTime, ClaudeDocumentExtractor.ClientFactory clientFactory) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.classification = Objects.requireNonNull(classification, "classification");
        Objects.requireNonNull(nanoTime, "nanoTime");
        Objects.requireNonNull(clientFactory, "clientFactory");
        this.prompt = PromptCatalog.loadClassification(classification.promptVersion());
        this.schema = ClaudeMessageCaller.OutputSchema.of(ClaudeOutputSchema.deriveClassification());
        this.costEstimator = new CostEstimator(properties.pricing(), classification.model());
        this.caller = new ClaudeMessageCaller(properties, nanoTime, clientFactory, LOG);
    }

    /** Configuración compartida con el extractor (clave, URL base, tiempo máximo, reintentos y precios). */
    ClaudeProperties properties() {
        return properties;
    }

    /** Configuración propia de la clasificación. */
    ClaudeClassificationProperties classification() {
        return classification;
    }

    /** El modelo configurado para clasificar; no necesita la clave. */
    @Override
    public Optional<LlmModel> model() {
        return Optional.of(new LlmModel(ClaudeMessageCaller.PROVIDER, classification.model()));
    }

    @Override
    public ClassifierOutput classify(Map<Integer, String> pageTexts) {
        DocumentClassifier.checkRequest(pageTexts);
        if (!caller.configured()) {
            throw caller.fail(LABEL, ExtractionFailureReason.NOT_CONFIGURED,
                    "El clasificador de Claude no está configurado: falta la variable de entorno ANTHROPIC_API_KEY",
                    null);
        }
        MessageCreateParams params = MessageCreateParams.builder()
                .model(classification.model())
                .maxTokens(classification.maxTokens())
                .system(prompt.text())
                .addUserMessage(DocumentRenderer.render(pageTexts))
                .outputConfig(ClaudeMessageCaller.outputConfig(schema, classification.effort()))
                .build();

        ClaudeMessageCaller.Response response = caller.send(params, LABEL);
        ExtractionMetadata metadata =
                caller.metadata(response, classification.model(), prompt.version(), costEstimator);
        JsonNode json = caller.interpret(response, schema, classification.maxTokens(), metadata, LABEL);
        ClassificationResult result = toClassification(json, metadata);
        LOG.info("Clasificación completada: candidatos={}, modelo={}, prompt={}, tokens de entrada={},"
                        + " tokens de salida={}, latencia={} ms, coste estimado={} USD",
                result.candidates(), metadata.model(), metadata.promptVersion(), metadata.inputTokens(),
                metadata.outputTokens(), metadata.latencyMillis(), metadata.estimatedCostUsd());
        return new ClassifierOutput(result, Optional.of(metadata));
    }

    /**
     * Construye la clasificación a partir de un JSON ya conforme al esquema (los candidatos son nombres del catálogo).
     * Los mensajes de error nunca copian el motivo.
     */
    private ClassificationResult toClassification(JsonNode json, ExtractionMetadata metadata) {
        List<DocumentType> candidates = new ArrayList<>();
        json.get("candidates").forEach(candidate -> candidates.add(DocumentType.fromText(candidate.stringValue())));
        if (candidates.isEmpty()) {
            throw caller.fail(LABEL, ExtractionFailureReason.INVALID_RESPONSE,
                    "La respuesta no trae ningún candidato (candidates vacío)", metadata);
        }
        if (new HashSet<>(candidates).size() != candidates.size()) {
            throw caller.fail(LABEL, ExtractionFailureReason.INVALID_RESPONSE,
                    "La respuesta repite candidatos en candidates: " + candidates, metadata);
        }
        String reason = json.get("reason").stringValue();
        if (reason.isBlank()) {
            throw caller.fail(LABEL, ExtractionFailureReason.INVALID_RESPONSE,
                    "La respuesta trae el motivo (reason) en blanco", metadata);
        }
        return new ClassificationResult(candidates, reason);
    }

    @Override
    public void close() {
        caller.close();
    }
}
