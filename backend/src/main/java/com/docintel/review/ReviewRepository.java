package com.docintel.review;

import java.util.Optional;
import java.util.UUID;

/** Puerto de persistencia de la revisión. La implementación con PostgreSQL vive en {@code document.persistence}. */
public interface ReviewRepository {

    /** Datos originales, estado e historial del documento con ese id, o vacío si no existe. */
    Optional<ReviewRecord> find(UUID id);

    /**
     * Guarda una acción y el estado que deja, de una sola vez y solo si la versión guardada es la esperada.
     *
     * @throws ReviewVersionConflictException si la versión guardada no es {@code expectedVersion}; no se escribe nada
     */
    void append(UUID id, int expectedVersion, ReviewAction action, ReviewStatus newStatus);
}
