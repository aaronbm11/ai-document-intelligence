package com.docintel.review;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Cambio aplicado, tal como queda en el historial. Los valores van en formato canónico: decimales con
 * {@code toPlainString()}, fechas ISO 8601 y texto tal cual.
 *
 * @param op operación, no nula
 * @param path ruta, no nula
 * @param previousValue valor anterior de un {@code SET}, o {@code null} si el campo estaba ausente
 * @param newValue valor nuevo de un {@code SET}, o {@code null} si el campo queda ausente
 * @param removedEntry contenido de la entrada borrada (nombre de campo a valor o {@code null}); solo en {@code REMOVE}
 */
public record AppliedChange(ChangeOperation op, String path, String previousValue, String newValue,
        Map<String, String> removedEntry) {

    public AppliedChange {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(path, "path");
        if (op != ChangeOperation.SET && (previousValue != null || newValue != null)) {
            throw new IllegalArgumentException(op + " no lleva valor anterior ni nuevo");
        }
        if ((op == ChangeOperation.REMOVE) != (removedEntry != null)) {
            throw new IllegalArgumentException("solo REMOVE lleva la entrada borrada: " + op);
        }
        // Map.copyOf no admite valores nulos.
        removedEntry = removedEntry == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(removedEntry));
    }
}
