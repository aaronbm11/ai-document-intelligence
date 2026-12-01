package com.docintel.document.api;

import com.docintel.processing.RejectionCode;
import java.util.Objects;

/**
 * El pipeline rechazó el PDF. Solo lleva el código: el mensaje del procesado (que puede nombrar la excepción del
 * parser) no sale de la API. {@link DocumentApiExceptionHandler} la convierte en un Problem Details 413 o 422.
 */
final class DocumentRejectedException extends RuntimeException {

    private final RejectionCode code;

    DocumentRejectedException(RejectionCode code) {
        super("PDF rechazado: " + code, null, false, false);
        this.code = Objects.requireNonNull(code, "code");
    }

    RejectionCode code() {
        return code;
    }
}
