package com.docintel.extraction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Clasificador falso para tests: en lugar de llamar a un LLM devuelve una clasificación configurada (con metadatos
 * opcionales), lanza una {@link ExtractionFailedException} dada o lanza una {@link RuntimeException} dada. En todos los
 * casos aplica {@link DocumentClassifier#checkRequest(Map)} y registra la invocación con su texto por página, en el
 * orden recibido.
 */
public final class FakeDocumentClassifier implements DocumentClassifier {

    private final ClassificationResult classification;
    private final ExtractionMetadata metadata;
    private final RuntimeException failure;
    private final List<Map<Integer, String>> invocations = new ArrayList<>();

    private FakeDocumentClassifier(
            ClassificationResult classification, ExtractionMetadata metadata, RuntimeException failure) {
        this.classification = classification;
        this.metadata = metadata;
        this.failure = failure;
    }

    /** Clasificador que devuelve los candidatos y el motivo dados, sin metadatos. */
    public static FakeDocumentClassifier returning(List<DocumentType> candidates, String reason) {
        return new FakeDocumentClassifier(new ClassificationResult(candidates, reason), null, null);
    }

    /** Clasificador que devuelve los candidatos dados con un motivo genérico, sin metadatos. */
    public static FakeDocumentClassifier returning(DocumentType... candidates) {
        return returning(List.of(candidates), "Motivo del clasificador falso");
    }

    /** Clasificador que lanza la excepción dada (la misma instancia) en cada invocación válida. */
    public static FakeDocumentClassifier failingWith(ExtractionFailedException failure) {
        return new FakeDocumentClassifier(null, null, Objects.requireNonNull(failure, "failure"));
    }

    /** Clasificador que lanza la excepción inesperada dada (la misma instancia) en cada invocación válida. */
    public static FakeDocumentClassifier throwing(RuntimeException failure) {
        return new FakeDocumentClassifier(null, null, Objects.requireNonNull(failure, "failure"));
    }

    /** Clasificador nuevo con la misma clasificación que además devuelve los metadatos dados (o ninguno si es nulo). */
    public FakeDocumentClassifier withMetadata(ExtractionMetadata value) {
        if (classification == null) {
            throw new IllegalStateException("un clasificador que falla no devuelve metadatos");
        }
        return new FakeDocumentClassifier(classification, value, null);
    }

    @Override
    public ClassifierOutput classify(Map<Integer, String> pageTexts) {
        DocumentClassifier.checkRequest(pageTexts);
        invocations.add(Collections.unmodifiableMap(new LinkedHashMap<>(pageTexts)));
        if (failure != null) {
            throw failure;
        }
        return new ClassifierOutput(classification, Optional.ofNullable(metadata));
    }

    /** Proveedor y modelo de los metadatos, o vacío si no los tiene. */
    @Override
    public Optional<LlmModel> model() {
        return Optional.ofNullable(metadata).map(value -> new LlmModel(value.provider(), value.model()));
    }

    public int invocationCount() {
        return invocations.size();
    }

    /** Texto por página de cada invocación, en orden. */
    public List<Map<Integer, String>> invocations() {
        return List.copyOf(invocations);
    }

    /** Texto por página de la única invocación (falla si no hay exactamente una). */
    public Map<Integer, String> onlyInvocation() {
        if (invocations.size() != 1) {
            throw new AssertionError("se esperaba 1 invocación y hay " + invocations.size());
        }
        return invocations.getFirst();
    }
}
