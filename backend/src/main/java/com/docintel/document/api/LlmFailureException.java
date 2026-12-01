package com.docintel.document.api;

import com.docintel.document.PipelineStage;
import com.docintel.extraction.ExtractionFailureReason;
import java.util.Objects;

/**
 * Falló una llamada al LLM en el pipeline. Solo lleva la etapa y el motivo: el mensaje de la excepción del adaptador
 * (que puede llevar el del proveedor) no sale de la API. {@link DocumentApiExceptionHandler} la convierte en un Problem
 * Details 502, 503 o 504.
 */
final class LlmFailureException extends RuntimeException {

    private final PipelineStage stage;
    private final ExtractionFailureReason reason;

    LlmFailureException(PipelineStage stage, ExtractionFailureReason reason) {
        super("Fallo del LLM en " + stage + ": " + reason, null, false, false);
        this.stage = Objects.requireNonNull(stage, "stage");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    PipelineStage stage() {
        return stage;
    }

    ExtractionFailureReason reason() {
        return reason;
    }
}
