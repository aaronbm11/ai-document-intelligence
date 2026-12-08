package com.docintel.review;

import java.util.List;
import java.util.Objects;

/** Resultado de intentar una acción de revisión. Solo {@link Applied} cambia algo. */
public sealed interface ReviewResult {

    /** La acción se ha guardado; lleva la revisión resultante. */
    record Applied(Review review) implements ReviewResult {

        public Applied {
            Objects.requireNonNull(review, "review");
        }
    }

    /** No hay ningún documento con ese id. */
    record NotFound() implements ReviewResult {}

    /** El documento ya está aprobado o rechazado. */
    record Closed() implements ReviewResult {}

    /** El documento no tiene datos extraídos: solo se puede rechazar. */
    record WithoutExtraction() implements ReviewResult {}

    /** La versión enviada no es la actual, o alguien se adelantó al guardar. */
    record VersionConflict() implements ReviewResult {}

    /** Hay datos no válidos; lleva todos los errores. */
    record Invalid(List<ReviewError> errors) implements ReviewResult {

        public Invalid {
            errors = List.copyOf(errors);
            if (errors.isEmpty()) {
                throw new IllegalArgumentException("errors no puede estar vacía");
            }
        }
    }
}
