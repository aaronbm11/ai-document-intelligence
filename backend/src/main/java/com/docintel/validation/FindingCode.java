package com.docintel.validation;

/** Códigos de hallazgo de la validación, cada uno con su severidad. */
public enum FindingCode {
    CAMPO_OBLIGATORIO_AUSENTE(Severity.ERROR),
    FORMATO_INVALIDO(Severity.ERROR),
    SIN_RESPALDO(Severity.ERROR),
    NIF_INVALIDO(Severity.ERROR),
    SUMA_LINEAS_INCOHERENTE(Severity.ERROR),
    TOTAL_INCOHERENTE(Severity.ERROR),
    CUOTA_IVA_INCOHERENTE(Severity.ERROR),
    VENCIMIENTO_ANTERIOR_A_EMISION(Severity.ERROR),
    SIN_LINEAS(Severity.ERROR),
    CANTIDAD_NO_POSITIVA(Severity.ERROR),
    REGLA_NO_EVALUABLE(Severity.WARNING);

    private final Severity severity;

    FindingCode(Severity severity) {
        this.severity = severity;
    }

    public Severity severity() {
        return severity;
    }
}
