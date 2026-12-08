package com.docintel.document.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * Fila de {@code document_content}: el PDF original, aparte de {@link DocumentEntity} para no leerlo al consultar.
 * Solo lo lee {@link DocumentEntityRepository#findContent}.
 */
@Entity
@Table(name = "document_content")
class DocumentContentEntity {

    @Id
    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Column(name = "content", nullable = false)
    private byte[] content;

    protected DocumentContentEntity() {}

    DocumentContentEntity(UUID documentId, byte[] content) {
        this.documentId = documentId;
        this.content = content;
    }
}
