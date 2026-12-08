package com.docintel.document.api;

/**
 * No hay ningún documento con el id pedido, o el id no es un UUID. {@link DocumentApiExceptionHandler} la convierte
 * en un 404 {@code document-not-found}.
 */
class DocumentNotFoundException extends RuntimeException {

    DocumentNotFoundException() {
        super("documento no encontrado");
    }
}
