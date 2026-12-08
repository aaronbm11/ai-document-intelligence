package com.docintel.document;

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
}
