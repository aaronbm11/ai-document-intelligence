package com.docintel.extraction;

import com.docintel.extraction.internal.RawExtractionNormalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Extractor falso para tests: en lugar de llamar a un LLM devuelve una salida bruta grabada, la pasa por el
 * normalizador real y registra cada invocación. No aporta metadatos de extracción.
 */
public final class FakeDocumentExtractor implements DocumentExtractor {

    /** Invocación registrada. */
    public record Invocation(DocumentType type, Map<Integer, String> pageTexts) {}

    private final JsonNode rawOutput;
    private final RawExtractionNormalizer normalizer = new RawExtractionNormalizer();
    private final List<Invocation> invocations = new ArrayList<>();
    private ExtractionResult lastResult;

    public FakeDocumentExtractor(JsonNode rawOutput) {
        this.rawOutput = rawOutput;
    }

    /** Extractor configurado con una fixture de {@code src/test/resources/fixtures/raw/}. */
    public static FakeDocumentExtractor fromFixture(String fixtureName) {
        return new FakeDocumentExtractor(RawFixtures.load(fixtureName));
    }

    @Override
    public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
        DocumentExtractor.checkRequest(type, pageTexts);
        invocations.add(new Invocation(type, Map.copyOf(pageTexts)));
        lastResult = normalizer.normalize(type, rawOutput);
        return lastResult;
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
