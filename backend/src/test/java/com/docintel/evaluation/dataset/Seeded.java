package com.docintel.evaluation.dataset;

/** Error sembrado a propósito en un documento del dataset. */
enum Seeded {
    NONE,
    /** NIF del emisor con el carácter de control incorrecto. */
    BAD_ISSUER_TAX_ID,
    /** Total impreso que no cuadra (+10,00). */
    TOTAL_OFF,
    /** Vencimiento anterior a la emisión. */
    DUE_BEFORE_ISSUE,
    /** Suma de líneas distinta de la base (−5,00). */
    LINES_OFF,
    /** Una cantidad 0 en la segunda línea de un albarán. */
    ZERO_QUANTITY,
    /** Albarán valorado con un total que no cuadra con sus líneas. */
    VALUED_TOTAL_OFF
}
