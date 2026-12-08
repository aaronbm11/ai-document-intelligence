package com.docintel.document.api;

import com.docintel.review.ReviewError;
import java.util.List;

/**
 * Los datos de una acción de revisión no son válidos. Lleva los campos y los códigos, no los valores enviados.
 * {@link DocumentApiExceptionHandler} la convierte en un 422 {@code invalid-review}.
 */
final class InvalidReviewException extends RuntimeException {

    private final transient List<ReviewError> errors;

    InvalidReviewException(List<ReviewError> errors) {
        super("revisión no válida", null, false, false);
        this.errors = List.copyOf(errors);
    }

    List<ReviewError> errors() {
        return errors;
    }
}
