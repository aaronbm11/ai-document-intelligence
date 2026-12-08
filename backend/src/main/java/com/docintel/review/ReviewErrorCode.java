package com.docintel.review;

/** Motivo por el que un dato de una acción de revisión no es válido. */
public enum ReviewErrorCode {
    /** Falta el dato o está en blanco. */
    REQUIRED,
    /** El texto supera su longitud máxima. */
    TOO_LONG,
    /** La acción lleva demasiados cambios. */
    TOO_MANY,
    /** El texto tiene caracteres de control, de formato o saltos de línea. */
    INVALID_CHARACTERS,
    /** La ruta no existe en los datos actuales, o no admite la operación. */
    UNKNOWN_PATH,
    /** El valor no cumple el formato de su campo. */
    INVALID_FORMAT
}
