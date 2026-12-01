package com.docintel.extraction;

import java.util.Optional;

/**
 * Salida de un {@link DocumentClassifier}: la clasificación y, si la implementación los tiene, los metadatos de la
 * llamada al LLM (los adaptadores reales siempre los traen; los falsos pueden no traerlos).
 *
 * @param classification clasificación, no nula
 * @param metadata metadatos de la llamada; {@code Optional} no nulo
 */
public record ClassifierOutput(ClassificationResult classification, Optional<ExtractionMetadata> metadata) {

    public ClassifierOutput {
        if (classification == null) {
            throw new IllegalArgumentException("classification no puede ser nula");
        }
        if (metadata == null) {
            throw new IllegalArgumentException("metadata no puede ser nulo: usa Optional.empty()");
        }
    }
}
