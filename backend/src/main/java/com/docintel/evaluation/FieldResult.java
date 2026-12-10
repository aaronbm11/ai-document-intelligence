package com.docintel.evaluation;

/** Resultado de comparar un campo esperado con el extraído (solo por su {@code value}). */
public enum FieldResult {
    /** Iguales, incluido ausente frente a ausente. */
    CORRECTO,
    /** Se esperaba valor y llega ausente. */
    OMITIDO,
    /** Se esperaba ausente y llega valor: el proyecto prohíbe inferir datos. */
    INVENTADO,
    /** Los dos tienen valor y no coinciden. */
    DISTINTO,
    /** No hay extracción del tipo esperado (fallo, clasificación errónea o sin texto). */
    SIN_EXTRACCION
}
