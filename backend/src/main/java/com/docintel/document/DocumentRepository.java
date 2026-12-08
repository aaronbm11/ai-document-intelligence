package com.docintel.document;

import com.docintel.review.ReviewStatus;
import java.util.Optional;
import java.util.UUID;

/**
 * Puerto de persistencia de los documentos completados. La implementación con PostgreSQL vive en
 * {@code document.persistence}; el núcleo no conoce JPA ni Spring.
 */
public interface DocumentRepository {

    /** Documento con ese id, o vacío si no existe. */
    Optional<StoredDocument> findById(UUID id);

    /** Documento con ese SHA-256 (hexadecimal en minúscula), o vacío si no existe. */
    Optional<StoredDocument> findBySha256(String sha256);

    /**
     * Guarda el documento, su contenido y sus llamadas al LLM de una sola vez.
     *
     * @throws DuplicateDocumentException si ya hay un documento con el mismo SHA-256; no queda nada guardado
     */
    void save(NewDocument document);

    /**
     * Página de la lista de documentos: los más recientes primero y, con la misma fecha, por id ascendente como texto.
     *
     * @param reviewStatus estado de revisión por el que filtrar, o vacío para todos
     * @param page número de página, desde 0; si no hay tantas, la página sale vacía
     * @param size tamaño de página, al menos 1
     */
    DocumentPage list(Optional<ReviewStatus> reviewStatus, int page, int size);

    /** PDF original del documento con ese id, o vacío si no existe. */
    Optional<DocumentContent> findContent(UUID id);
}
