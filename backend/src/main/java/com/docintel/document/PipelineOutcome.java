package com.docintel.document;

/** Resultado de un flujo completado. */
public enum PipelineOutcome {
    /** Se clasificó como factura o albarán, se extrajo y se validó. */
    EXTRACTED,
    /** No es una factura ni un albarán. */
    UNSUPPORTED,
    /** La clasificación tiene varios candidatos: necesita una persona. */
    AMBIGUOUS,
    /** Ninguna página tiene texto: no se ha llamado al LLM. */
    NO_TEXT
}
