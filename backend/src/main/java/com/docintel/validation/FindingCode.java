package com.docintel.validation;

/** Códigos de hallazgo de la validación, cada uno con su severidad y su número de argumentos. */
public enum FindingCode {
    /** Sin argumentos. */
    CAMPO_OBLIGATORIO_AUSENTE(Severity.ERROR, 0),
    /** Argumentos: texto original del valor. */
    FORMATO_INVALIDO(Severity.ERROR, 1),
    /** Sin argumentos: la cita y la página ya están en el campo extraído. */
    SIN_RESPALDO(Severity.ERROR, 0),
    /** Argumentos: identificador fiscal. */
    NIF_INVALIDO(Severity.ERROR, 1),
    /** Argumentos: suma de las líneas e importe del campo comparado. */
    SUMA_LINEAS_INCOHERENTE(Severity.ERROR, 2),
    /** Argumentos: total y base + IVA − IRPF. */
    TOTAL_INCOHERENTE(Severity.ERROR, 2),
    /** Argumentos: cuota y base × tipo / 100. */
    CUOTA_IVA_INCOHERENTE(Severity.ERROR, 2),
    /** Argumentos: fecha de vencimiento y fecha de emisión. */
    VENCIMIENTO_ANTERIOR_A_EMISION(Severity.ERROR, 2),
    /** Sin argumentos. */
    SIN_LINEAS(Severity.ERROR, 0),
    /** Argumentos: cantidad. */
    CANTIDAD_NO_POSITIVA(Severity.ERROR, 1),
    /** Sin argumentos. */
    REGLA_NO_EVALUABLE(Severity.WARNING, 0);

    private final Severity severity;
    private final int argumentCount;

    FindingCode(Severity severity, int argumentCount) {
        this.severity = severity;
        this.argumentCount = argumentCount;
    }

    public Severity severity() {
        return severity;
    }

    /** Número de argumentos del hallazgo. */
    public int argumentCount() {
        return argumentCount;
    }
}
