package com.docintel.extraction;

import com.docintel.extraction.internal.RawExtractionNormalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Extractor falso para tests: en lugar de llamar a un LLM devuelve una salida bruta grabada, la pasa por el
 * normalizador real y registra cada invocación. Por defecto no aporta metadatos de extracción; con
 * {@link #withMetadata(ExtractionMetadata)} los adjunta al resultado. Creado con
 * {@link #failingWith(ExtractionFailedException)}, en lugar de devolver un resultado lanza la excepción dada (con los
 * metadatos que traiga), tras registrar igualmente la invocación.
 */
public final class FakeDocumentExtractor implements DocumentExtractor {

    /** Invocación registrada. */
    public record Invocation(DocumentType type, Map<Integer, String> pageTexts) {}

    private final JsonNode rawOutput;
    private final ExtractionFailedException failure;
    private final ExtractionMetadata metadata;
    private final RawExtractionNormalizer normalizer = new RawExtractionNormalizer();
    private final List<Invocation> invocations = new ArrayList<>();
    private ExtractionResult lastResult;

    public FakeDocumentExtractor(JsonNode rawOutput) {
        this(rawOutput, null);
    }

    private FakeDocumentExtractor(JsonNode rawOutput, ExtractionFailedException failure) {
        this(rawOutput, failure, null);
    }

    private FakeDocumentExtractor(JsonNode rawOutput, ExtractionFailedException failure, ExtractionMetadata metadata) {
        this.rawOutput = rawOutput;
        this.failure = failure;
        this.metadata = metadata;
    }

    /** Extractor nuevo con la misma salida bruta que adjunta los metadatos dados a cada resultado. */
    public FakeDocumentExtractor withMetadata(ExtractionMetadata value) {
        if (failure != null) {
            throw new IllegalStateException("un extractor que falla lleva los metadatos en su excepción");
        }
        return new FakeDocumentExtractor(rawOutput, null, Objects.requireNonNull(value, "metadata"));
    }

    /** Extractor que, en cada invocación válida, la registra y lanza la excepción dada (la misma instancia). */
    public static FakeDocumentExtractor failingWith(ExtractionFailedException failure) {
        return new FakeDocumentExtractor(null, Objects.requireNonNull(failure, "failure"));
    }

    /** Extractor configurado con una fixture de {@code src/test/resources/fixtures/raw/}. */
    public static FakeDocumentExtractor fromFixture(String fixtureName) {
        return new FakeDocumentExtractor(RawFixtures.load(fixtureName));
    }

    @Override
    public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
        DocumentExtractor.checkRequest(type, pageTexts);
        invocations.add(new Invocation(type, Map.copyOf(pageTexts)));
        if (failure != null) {
            throw failure;
        }
        ExtractionResult result = normalizer.normalize(type, rawOutput);
        lastResult = metadata == null ? result : result.withMetadata(metadata);
        return lastResult;
    }

    /** Proveedor y modelo de los metadatos, o vacío si no los tiene. */
    @Override
    public Optional<LlmModel> model() {
        return Optional.ofNullable(metadata).map(value -> new LlmModel(value.provider(), value.model()));
    }

    public int invocationCount() {
        return invocations.size();
    }

    /** Último resultado devuelto, o {@code null} si no se ha invocado. */
    public ExtractionResult lastResult() {
        return lastResult;
    }

    public List<Invocation> invocations() {
        return List.copyOf(invocations);
    }
}
