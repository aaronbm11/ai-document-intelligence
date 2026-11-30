package com.docintel.extraction;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Resultado de clasificar un documento: lista no vacía y sin duplicados de tipos candidatos y motivo obligatorio.
 * Con un único candidato, ese es el tipo del documento; con varios, la clasificación es ambigua.
 */
public record ClassificationResult(List<DocumentType> candidates, String reason) {

    public ClassificationResult {
        if (candidates == null || candidates.isEmpty()) {
            throw new IllegalArgumentException("la lista de candidatos no puede estar vacía");
        }
        if (candidates.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("la lista de candidatos no puede contener nulos");
        }
        if (new HashSet<>(candidates).size() != candidates.size()) {
            throw new IllegalArgumentException("la lista de candidatos no puede tener duplicados: " + candidates);
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("el motivo de la clasificación no puede ser nulo ni estar en blanco");
        }
        candidates = List.copyOf(candidates);
    }

    public boolean isAmbiguous() {
        return candidates.size() > 1;
    }

    /** Tipo resuelto si hay un único candidato; vacío si la clasificación es ambigua. */
    public Optional<DocumentType> resolvedType() {
        return isAmbiguous() ? Optional.empty() : Optional.of(candidates.getFirst());
    }
}
