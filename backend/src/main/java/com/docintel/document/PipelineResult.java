package com.docintel.document;

import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionResult;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.RejectionCode;
import com.docintel.validation.ValidationDecision;
import com.docintel.validation.ValidationReport;
import java.util.Optional;

/**
 * Resultado de llevar un PDF por el flujo completo: rechazado ({@link Rejected}), fallido por el LLM
 * ({@link Failed}) o completado ({@link Completed}).
 */
public sealed interface PipelineResult {

    /**
     * El PDF no se acepta.
     *
     * @param code código de rechazo del procesado
     * @param message mensaje del procesado (solo para el log; puede nombrar la excepción del parser)
     */
    record Rejected(RejectionCode code, String message) implements PipelineResult {

        public Rejected {
            if (code == null) {
                throw new IllegalArgumentException("code no puede ser nulo");
            }
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("message no puede ser nulo ni estar en blanco");
            }
        }
    }

    /**
     * Falló una llamada al LLM.
     *
     * @param stage etapa en la que falló
     * @param reason motivo del fallo
     * @param message mensaje de la excepción (solo para el log; puede llevar el mensaje del proveedor)
     * @param usage llamadas acumuladas, incluida la fallida si trajo metadatos
     */
    record Failed(PipelineStage stage, ExtractionFailureReason reason, String message, LlmUsage usage)
            implements PipelineResult {

        public Failed {
            if (stage == null || reason == null || usage == null) {
                throw new IllegalArgumentException("stage, reason y usage no pueden ser nulos");
            }
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("message no puede ser nulo ni estar en blanco");
            }
        }
    }

    /**
     * El flujo terminó. Invariantes (se comprueban al construir; si no se cumplen,
     * {@link IllegalArgumentException}):
     *
     * <ul>
     *   <li>{@code EXTRACTED}: hay extracción y validación; el estado es el de la validación; la clasificación tiene un
     *       único candidato {@code INVOICE} o {@code DELIVERY_NOTE}, igual al tipo de la extracción.
     *   <li>{@code UNSUPPORTED}: clasificación {@code [UNSUPPORTED]}, estado {@code UNSUPPORTED}, sin extracción ni
     *       validación.
     *   <li>{@code AMBIGUOUS}: clasificación con varios candidatos, estado {@code NEEDS_REVIEW}, sin extracción ni
     *       validación.
     *   <li>{@code NO_TEXT}: estado {@code NEEDS_REVIEW}, sin clasificación, extracción, validación ni llamadas.
     * </ul>
     */
    record Completed(
            PipelineOutcome outcome,
            DocumentStatus status,
            ProcessedDocument processing,
            Optional<ClassificationResult> classification,
            Optional<ExtractionResult> extraction,
            Optional<ValidationReport> validation,
            LlmUsage usage) implements PipelineResult {

        public Completed {
            if (outcome == null || status == null || processing == null || classification == null
                    || extraction == null || validation == null || usage == null) {
                throw new IllegalArgumentException("ningún componente de Completed puede ser nulo");
            }
            boolean extracted = outcome == PipelineOutcome.EXTRACTED;
            if (extraction.isPresent() != extracted || validation.isPresent() != extracted) {
                throw new IllegalArgumentException("solo EXTRACTED lleva extracción y validación: " + outcome);
            }
            switch (outcome) {
                case EXTRACTED -> checkExtracted(status, classification, extraction.get(), validation.get());
                case UNSUPPORTED -> {
                    require(status == DocumentStatus.UNSUPPORTED, "UNSUPPORTED exige el estado UNSUPPORTED");
                    require(classification.map(c -> c.resolvedType().equals(Optional.of(DocumentType.UNSUPPORTED)))
                            .orElse(false), "UNSUPPORTED exige la clasificación [UNSUPPORTED]");
                }
                case AMBIGUOUS -> {
                    require(status == DocumentStatus.NEEDS_REVIEW, "AMBIGUOUS exige el estado NEEDS_REVIEW");
                    require(classification.map(ClassificationResult::isAmbiguous).orElse(false),
                            "AMBIGUOUS exige una clasificación con varios candidatos");
                }
                case NO_TEXT -> {
                    require(status == DocumentStatus.NEEDS_REVIEW, "NO_TEXT exige el estado NEEDS_REVIEW");
                    require(classification.isEmpty(), "NO_TEXT no lleva clasificación");
                    require(usage.calls().isEmpty(), "NO_TEXT no lleva llamadas al LLM");
                }
            }
        }

        private static void checkExtracted(DocumentStatus status, Optional<ClassificationResult> classification,
                ExtractionResult extraction, ValidationReport validation) {
            DocumentType type = classification.flatMap(ClassificationResult::resolvedType).orElse(null);
            require(type == DocumentType.INVOICE || type == DocumentType.DELIVERY_NOTE,
                    "EXTRACTED exige una clasificación de un único candidato INVOICE o DELIVERY_NOTE");
            require(extraction.type() == type, "el tipo de la extracción no coincide con la clasificación");
            require(status == statusOf(validation.decision()), "el estado no coincide con la validación");
        }

        /** Estado que corresponde a la decisión de la validación. */
        static DocumentStatus statusOf(ValidationDecision decision) {
            return switch (decision) {
                case VALID -> DocumentStatus.VALID;
                case NEEDS_REVIEW -> DocumentStatus.NEEDS_REVIEW;
            };
        }

        private static void require(boolean condition, String message) {
            if (!condition) {
                throw new IllegalArgumentException(message);
            }
        }
    }
}
