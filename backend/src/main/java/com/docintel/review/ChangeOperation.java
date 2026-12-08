package com.docintel.review;

/** Operación de un cambio sobre los datos extraídos. */
public enum ChangeOperation {
    /** Cambia el valor de un campo hoja, o lo deja ausente. */
    SET,
    /** Añade una entrada vacía al final de una lista. */
    ADD,
    /** Borra una entrada de una lista. */
    REMOVE
}
