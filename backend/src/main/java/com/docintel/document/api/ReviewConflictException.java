package com.docintel.document.api;

import java.util.Objects;

/**
 * La acción de revisión no se puede hacer en el estado actual del documento. {@link DocumentApiExceptionHandler} la
 * convierte en un 409 con el {@code type} de su motivo.
 */
final class ReviewConflictException extends RuntimeException {

    /** Motivo del conflicto y su {@code type}. */
    enum Reason {
        CLOSED("review-closed"),
        WITHOUT_EXTRACTION("document-without-extraction"),
        VERSION("version-conflict");

        private final String slug;

        Reason(String slug) {
            this.slug = slug;
        }

        String slug() {
            return slug;
        }
    }

    private final Reason reason;

    ReviewConflictException(Reason reason) {
        super("acción de revisión no permitida: " + reason, null, false, false);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    Reason reason() {
        return reason;
    }
}
