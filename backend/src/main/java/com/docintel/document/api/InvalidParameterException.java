package com.docintel.document.api;

/**
 * Un parámetro de la lista de documentos no es válido. {@link DocumentApiExceptionHandler} la convierte en un 400
 * {@code invalid-parameter}.
 */
final class InvalidParameterException extends RuntimeException {

    InvalidParameterException() {
        super("parámetro no válido", null, false, false);
    }
}
