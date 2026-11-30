package com.docintel.validation;

import java.util.List;
import java.util.Objects;

/**
 * Resultado de validar una extracción: la decisión global y todos los hallazgos, en orden. La decisión es
 * {@code NEEDS_REVIEW} si hay algún hallazgo {@code ERROR}; los {@code WARNING} se informan sin cambiarla.
 */
public record ValidationReport(ValidationDecision decision, List<Finding> findings) {

    public ValidationReport {
        Objects.requireNonNull(decision, "decision");
        findings = List.copyOf(findings);
        if (decision != decide(findings)) {
            throw new IllegalArgumentException("la decisión " + decision + " no corresponde a los hallazgos");
        }
    }

    public static ValidationReport of(List<Finding> findings) {
        return new ValidationReport(decide(findings), findings);
    }

    private static ValidationDecision decide(List<Finding> findings) {
        return findings.stream().anyMatch(f -> f.severity() == Severity.ERROR)
                ? ValidationDecision.NEEDS_REVIEW
                : ValidationDecision.VALID;
    }
}
