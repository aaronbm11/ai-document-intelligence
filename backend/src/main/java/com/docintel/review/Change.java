package com.docintel.review;

import java.util.Objects;

/**
 * Cambio pedido por una persona.
 *
 * @param op operación, no nula
 * @param path ruta del campo ({@code lines[0].amount}), de la lista ({@code lines}) o de la entrada ({@code lines[0]})
 * @param value valor nuevo como texto, o {@code null} para dejar el campo ausente; siempre {@code null} en {@code ADD}
 *     y {@code REMOVE}
 */
public record Change(ChangeOperation op, String path, String value) {

    public Change {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(path, "path");
        if (op != ChangeOperation.SET && value != null) {
            throw new IllegalArgumentException(op + " no lleva valor");
        }
    }
}
