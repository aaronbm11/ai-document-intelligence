package com.docintel.review;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Acción de revisión del historial.
 *
 * @param version versión del documento después de la acción, desde 1
 * @param type tipo, no nulo
 * @param reviewer nombre de quien la hizo, no nulo; nadie lo verifica
 * @param reason motivo, o {@code null}; siempre {@code null} en una corrección
 * @param createdAt fecha, no nula
 * @param changes cambios aplicados, en orden; vacía salvo en las correcciones
 */
public record ReviewAction(int version, ReviewActionType type, String reviewer, String reason, Instant createdAt,
        List<AppliedChange> changes) {

    public ReviewAction {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(reviewer, "reviewer");
        Objects.requireNonNull(createdAt, "createdAt");
        changes = List.copyOf(changes);
        if (version < 1) {
            throw new IllegalArgumentException("la versión de una acción debe ser mayor o igual que 1: " + version);
        }
        if ((type == ReviewActionType.CORRECTION) == changes.isEmpty()) {
            throw new IllegalArgumentException("solo las correcciones llevan cambios, al menos uno: " + type);
        }
    }
}
