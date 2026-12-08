package com.docintel.review;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio en memoria que imita el puerto {@link ReviewRepository}: {@code append} comprueba la versión como el de
 * verdad y lanza {@link ReviewVersionConflictException} sin cambiar nada si no es la esperada.
 * Con {@link #failNextFind(RuntimeException)}, el siguiente {@code find} falla.
 */
public final class InMemoryReviewRepository implements ReviewRepository {

    private final Map<UUID, ReviewRecord> records = new LinkedHashMap<>();
    private RuntimeException nextFindFailure;

    /** Registra un documento, con su estado y su historial. */
    public synchronized void add(ReviewRecord saved) {
        records.put(saved.id(), saved);
    }

    /** Vacía el repositorio y desactiva {@link #failNextFind(RuntimeException)}. */
    public synchronized void clear() {
        records.clear();
        nextFindFailure = null;
    }

    /** El siguiente {@code find}, y solo ese, lanza la excepción dada. */
    public synchronized void failNextFind(RuntimeException failure) {
        nextFindFailure = failure;
    }

    @Override
    public synchronized Optional<ReviewRecord> find(UUID id) {
        if (nextFindFailure != null) {
            RuntimeException failure = nextFindFailure;
            nextFindFailure = null;
            throw failure;
        }
        return Optional.ofNullable(records.get(id));
    }

    @Override
    public synchronized void append(UUID id, int expectedVersion, ReviewAction action, ReviewStatus newStatus) {
        ReviewRecord saved = records.get(id);
        if (saved == null || saved.version() != expectedVersion) {
            throw new ReviewVersionConflictException();
        }
        records.put(id, saved.with(action, newStatus));
    }
}
