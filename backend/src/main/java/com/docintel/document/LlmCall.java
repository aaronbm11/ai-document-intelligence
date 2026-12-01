package com.docintel.document;

import com.docintel.extraction.ExtractionMetadata;

/**
 * Llamada al LLM registrada por el pipeline: su etapa y sus metadatos.
 *
 * @param stage etapa, no nula
 * @param metadata metadatos de la llamada, no nulos
 */
public record LlmCall(PipelineStage stage, ExtractionMetadata metadata) {

    public LlmCall {
        if (stage == null) {
            throw new IllegalArgumentException("stage no puede ser nula");
        }
        if (metadata == null) {
            throw new IllegalArgumentException("metadata no puede ser nulo");
        }
    }
}
