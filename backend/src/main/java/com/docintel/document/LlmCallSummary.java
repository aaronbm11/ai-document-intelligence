package com.docintel.document;

import java.util.Objects;

/**
 * Llamada al LLM de un documento de la lista: solo qué modelo hizo cada etapa.
 *
 * @param stage etapa, no nula
 * @param provider proveedor, no nulo
 * @param model modelo exacto que se guardó al procesar, no nulo
 */
public record LlmCallSummary(PipelineStage stage, String provider, String model) {

    public LlmCallSummary {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(model, "model");
    }
}
