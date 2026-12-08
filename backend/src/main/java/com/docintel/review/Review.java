package com.docintel.review;

import com.docintel.extraction.ExtractionResult;
import com.docintel.validation.ValidationDecision;
import com.docintel.validation.ValidationReport;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Revisión de un documento tal como se muestra: estado, datos actuales e historial.
 *
 * @param status estado de revisión
 * @param version número de acciones hechas
 * @param extraction extracción actual: la original con todas las correcciones aplicadas
 * @param validation validación actual
 * @param correctedPaths rutas de los campos corregidos, en el orden de los campos
 * @param history acciones, en orden
 */
public record Review(ReviewStatus status, int version, Optional<ExtractionResult> extraction,
        Optional<ValidationReport> validation, List<String> correctedPaths, List<ReviewAction> history) {

    public Review {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(extraction, "extraction");
        Objects.requireNonNull(validation, "validation");
        correctedPaths = List.copyOf(correctedPaths);
        history = List.copyOf(history);
    }

    /** ¿Tienen los datos actuales algún hallazgo {@code ERROR}? */
    boolean hasErrors() {
        return validation.map(report -> report.decision() == ValidationDecision.NEEDS_REVIEW).orElse(false);
    }
}
