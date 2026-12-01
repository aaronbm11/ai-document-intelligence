package com.docintel.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Tests unitarios de la decisión global con listas sintéticas (los escenarios de la spec están en InvoiceValidatorTest). */
class ValidationReportTest {

    private static final Finding WARNING =
            Finding.of(FindingCode.REGLA_NO_EVALUABLE, "lines[1].amount");
    private static final Finding ERROR = Finding.of(FindingCode.TOTAL_INCOHERENTE, "total", "180.00", "181.50");

    // Spec: field-validation / Requirement: Decisión global
    @Test
    void sinHallazgosEsValido() {
        ValidationReport report = ValidationReport.of(List.of());

        assertThat(report.decision()).isEqualTo(ValidationDecision.VALID);
        assertThat(report.findings()).isEmpty();
    }

    // Spec: field-validation / Requirement: Decisión global
    @Test
    void soloAvisosEsValidoYSeDevuelven() {
        ValidationReport report = ValidationReport.of(List.of(WARNING));

        assertThat(report.decision()).isEqualTo(ValidationDecision.VALID);
        assertThat(report.findings()).containsExactly(WARNING);
    }

    // Spec: field-validation / Requirement: Decisión global
    @Test
    void unErrorObligaARevision() {
        assertThat(ValidationReport.of(List.of(WARNING, ERROR)).decision()).isEqualTo(ValidationDecision.NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Hallazgos de validación
    @Test
    void losHallazgosSeDevuelvenTodosYEnOrden() {
        Finding second = Finding.of(FindingCode.NIF_INVALIDO, "issuer.taxId", "B12345678");

        assertThat(ValidationReport.of(List.of(ERROR, WARNING, second)).findings())
                .containsExactly(ERROR, WARNING, second);
    }

    @Test
    void cadaCodigoTieneSuSeveridad() {
        assertThat(FindingCode.REGLA_NO_EVALUABLE.severity()).isEqualTo(Severity.WARNING);
        assertThat(ERROR.severity()).isEqualTo(Severity.ERROR);
        assertThat(WARNING.severity()).isEqualTo(Severity.WARNING);
    }

    @Test
    void laDecisionDebeCorresponderALosHallazgos() {
        assertThatThrownBy(() -> new ValidationReport(ValidationDecision.VALID, List.of(ERROR)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: field-validation / Requirement: Hallazgos de validación
    @Test
    void laSeveridadDebeSerLaDelCodigo() {
        assertThatThrownBy(() -> new Finding(FindingCode.TOTAL_INCOHERENTE, Severity.WARNING, "total", List.of("180.00", "181.50")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Finding(FindingCode.REGLA_NO_EVALUABLE, Severity.ERROR, "total", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
