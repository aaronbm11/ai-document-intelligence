package com.docintel.document.api;

import com.docintel.review.Change;
import com.docintel.review.ChangeOperation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Cuerpo JSON de una acción de revisión. Marca los tipos que lee {@link ReviewRequestConverter}, con un Jackson
 * estricto. Las anotaciones cubren solo la forma, que no depende del documento; el nombre, el motivo, las longitudes y
 * los cambios los comprueba {@code review}, que da todos los errores a la vez después de los 404 y los 409.
 */
public sealed interface ReviewRequest {

    /** Corrección: versión que se estaba viendo, nombre y cambios, en orden. */
    record Correction(
            @NotNull @PositiveOrZero Integer version,
            String reviewer,
            @NotNull List<@NotNull @Valid ChangeItem> changes) implements ReviewRequest {

        List<Change> toChanges() {
            return changes.stream().map(ChangeItem::toChange).toList();
        }
    }

    /** Aprobación o rechazo: versión que se estaba viendo, nombre y motivo. */
    record Decision(@NotNull @PositiveOrZero Integer version, String reviewer, String reason)
            implements ReviewRequest {}

    /**
     * Cambio pedido. {@code value} es un {@link JsonNode} para distinguir un {@code null}, que deja el campo ausente,
     * de un valor olvidado, que no puede borrar un dato: {@code null} de Java si la clave no está.
     */
    record ChangeItem(@NotNull ChangeOperation op, @NotNull String path, JsonNode value) {

        /** {@code SET} lleva una cadena o {@code null}; {@code ADD} y {@code REMOVE} no llevan valor. */
        @AssertTrue
        boolean isValueValid() {
            if (op == null) {
                return true; // Ya lo señala @NotNull.
            }
            return op == ChangeOperation.SET
                    ? value != null && (value.isString() || value.isNull())
                    : value == null;
        }

        Change toChange() {
            return new Change(op, path, value == null || value.isNull() ? null : value.stringValue());
        }
    }
}
