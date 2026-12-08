package com.docintel.document;

import com.docintel.extraction.DocumentType;
import com.docintel.review.InMemoryReviewRepository;
import com.docintel.review.ReviewRecord;
import com.docintel.review.ReviewStatus;
import java.util.ArrayList;
import java.util.Comparator;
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
 *   <li>{@link #alwaysDuplicate()}: {@code save} lanza siempre la excepción y la búsqueda por hash nunca encuentra
 *       nada.
 * </ul>
 *
 * <p>Cada documento guardado se registra también en un {@link InMemoryReviewRepository}, de donde la lista lee su
 * estado de revisión.
 */
public final class InMemoryDocumentRepository implements DocumentRepository {

    /** Orden de la lista; los ids se comparan como texto, porque {@code UUID.compareTo} no ordena como PostgreSQL. */
    private static final Comparator<StoredDocument> NEWEST_FIRST = Comparator
            .comparing(StoredDocument::createdAt, Comparator.reverseOrder())
            .thenComparing(document -> document.id().toString());

    private final Map<UUID, StoredDocument> documents = new LinkedHashMap<>();
    private final Map<UUID, byte[]> contents = new LinkedHashMap<>();
    private final InMemoryReviewRepository reviews = new InMemoryReviewRepository();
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
        contents.clear();
        reviews.clear();
        racer = null;
        firstLookupMisses = false;
        alwaysDuplicate = false;
    }

    /** Revisión de los documentos guardados. */
    public InMemoryReviewRepository reviews() {
        return reviews;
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
            put(racer);
            racer = null;
        }
        if (documents.values().stream().anyMatch(stored -> stored.sha256().equals(document.sha256()))) {
            throw new DuplicateDocumentException(document.sha256());
        }
        if (documents.containsKey(document.id())) {
            throw new IllegalStateException("id repetido: " + document.id());
        }
        put(new StoredDocument(document.id(), document.sha256(), document.createdAt(), document.result()));
        contents.put(document.id(), document.content());
    }

    private void put(StoredDocument document) {
        PipelineResult.Completed result = document.result();
        documents.put(document.id(), document);
        reviews.add(new ReviewRecord(document.id(), result.extraction(), result.validation(),
                result.processing().pageTexts(),
                ReviewStatus.initial(result.status() == DocumentStatus.NEEDS_REVIEW), 0, List.of()));
    }

    @Override
    public synchronized DocumentPage list(Optional<ReviewStatus> reviewStatus, int page, int size) {
        List<DocumentSummary> matching = documents.values().stream().sorted(NEWEST_FIRST)
                .map(this::summary)
                .filter(summary -> reviewStatus.isEmpty() || reviewStatus.get() == summary.reviewStatus())
                .toList();
        List<DocumentSummary> items = matching.stream().skip((long) page * size).limit(size).toList();
        return new DocumentPage(items, page, size, matching.size());
    }

    private DocumentSummary summary(StoredDocument document) {
        PipelineResult.Completed result = document.result();
        DocumentType type = switch (result.outcome()) {
            case EXTRACTED -> result.extraction().orElseThrow().type();
            case UNSUPPORTED -> DocumentType.UNSUPPORTED;
            case AMBIGUOUS, NO_TEXT -> null;
        };
        return new DocumentSummary(document.id(), result.processing().metadata().fileName(), document.createdAt(),
                result.processing().metadata().pageCount(), result.status(), result.outcome(), type,
                reviews.find(document.id()).orElseThrow().status(), result.usage().calls().stream()
                        .map(call -> new LlmCallSummary(call.stage(), call.metadata().provider(),
                                call.metadata().model()))
                        .toList());
    }

    @Override
    public synchronized Optional<DocumentContent> findContent(UUID id) {
        return Optional.ofNullable(contents.get(id)).map(content -> new DocumentContent(
                documents.get(id).result().processing().metadata().fileName(), content));
    }
}
