package com.docintel.review;

/** La versión guardada del documento no es la esperada: otra acción se guardó antes. No se ha escrito nada. */
public class ReviewVersionConflictException extends RuntimeException {

    public ReviewVersionConflictException() {
        super("la versión guardada de la revisión no es la esperada");
    }
}
