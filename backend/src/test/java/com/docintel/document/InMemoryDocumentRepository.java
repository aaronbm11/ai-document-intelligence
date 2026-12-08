package com.docintel.document;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio en memoria que imita el puerto {@link DocumentRepository}: lanza {@link DuplicateDocumentException} si el
 * hash ya está guardado. Tiene dos modos para los escenarios de carrera:
 *
 * <ul>
 *   <li>{@link #raceWith(StoredDocument)}: la primera búsqueda por hash no encuentra nada y, justo antes del primer
 *       {@code save}, se guarda el documento ajeno indicado;
 *   <li>{@link #alwaysDuplicate()}: {@code save} lanza siempre la excepción y la búsqueda por hash nunca encuentra nada.
 * </ul>
 */
public final class InMemoryDocumentRepository implements DocumentRepository {

    private final Map<UUID, StoredDocument> documents = new LinkedHashMap<>();
    private StoredDocument racer;
    private boolean firstLookupMisses;
    private boolean alwaysDuplicate;

    /** Modo carrera: la primera búsqueda falla y {@code other} se guarda justo antes del primer {@code save}. */
    public synchronized InMemoryDocumentRepository raceWith(StoredDocument other) {
        racer = other;
        firstLookupMisses = true;
        return this;
    }

    /** Modo en el que {@code save} lanza siempre {@link DuplicateDocumentException} y nada se encuentra por hash. */
    public synchronized InMemoryDocumentRepository alwaysDuplicate() {
        alwaysDuplicate = true;
        return this;
    }

    /** Vacía el repositorio y quita los modos especiales. */
    public synchronized void clear() {
        documents.clear();
        racer = null;
        firstLookupMisses = false;
        alwaysDuplicate = false;
    }

    /** Documentos guardados, en orden de guardado. */
    public synchronized List<StoredDocument> documents() {
        return new ArrayList<>(documents.values());
    }

    @Override
    public synchronized Optional<StoredDocument> findById(UUID id) {
        return Optional.ofNullable(documents.get(id));
    }

    @Override
    public synchronized Optional<StoredDocument> findBySha256(String sha256) {
        if (alwaysDuplicate) {
            return Optional.empty();
        }
        if (firstLookupMisses) {
            firstLookupMisses = false;
            return Optional.empty();
        }
        return documents.values().stream().filter(document -> document.sha256().equals(sha256)).findFirst();
    }

    @Override
    public synchronized void save(NewDocument document) {
        if (alwaysDuplicate) {
            throw new DuplicateDocumentException(document.sha256());
        }
        if (racer != null) {
            documents.put(racer.id(), racer);
            racer = null;
        }
        if (documents.values().stream().anyMatch(stored -> stored.sha256().equals(document.sha256()))) {
            throw new DuplicateDocumentException(document.sha256());
        }
        if (documents.containsKey(document.id())) {
            throw new IllegalStateException("id repetido: " + document.id());
        }
        documents.put(document.id(), new StoredDocument(document.id(), document.sha256(), document.createdAt(),
                document.result()));
    }
}
