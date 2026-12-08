package com.docintel.document.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Fila de {@code document}: metadatos en columnas y el resultado completo en {@code result} (jsonb, formato propio
 * versionado de {@link ResultJsonCodec}), que no cambia nunca. El estado y la versión de la revisión solo los cambia
 * {@link DocumentEntityRepository#updateReview}. No tiene asociaciones: el PDF ({@link DocumentContentEntity}) y las
 * llamadas al LLM ({@link LlmCallEntity}) comparten el id y se leen con consultas propias. Se guarda siempre con
 * {@code EntityManager.persist}, nunca con {@code merge}.
 */
@Entity
@Table(name = "document")
class DocumentEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", nullable = false, length = 64)
    private String sha256;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "page_count", nullable = false)
    private int pageCount;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "outcome", nullable = false, length = 20)
    private String outcome;

    @Column(name = "document_type", length = 20)
    private String documentType;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "result_format_version", nullable = false)
    private short resultFormatVersion;

    /** JSON ya serializado por {@link ResultJsonCodec}: Hibernate no serializa ningún objeto. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result", nullable = false)
    private String result;

    @Column(name = "review_status", nullable = false, length = 20)
    private String reviewStatus;

    /** Número de acciones de revisión hechas. */
    @Column(name = "review_version", nullable = false)
    private int reviewVersion;

    protected DocumentEntity() {}

    /** Fila de un documento nuevo, con la revisión en la versión 0. */
    DocumentEntity(UUID id, String sha256, String fileName, long sizeBytes, int pageCount, String status,
            String outcome, String documentType, Instant createdAt, short resultFormatVersion, String result,
            String reviewStatus) {
        this.id = id;
        this.sha256 = sha256;
        this.fileName = fileName;
        this.sizeBytes = sizeBytes;
        this.pageCount = pageCount;
        this.status = status;
        this.outcome = outcome;
        this.documentType = documentType;
        this.createdAt = createdAt;
        this.resultFormatVersion = resultFormatVersion;
        this.result = result;
        this.reviewStatus = reviewStatus;
        this.reviewVersion = 0;
    }

    UUID id() {
        return id;
    }

    String sha256() {
        return sha256;
    }

    String fileName() {
        return fileName;
    }

    long sizeBytes() {
        return sizeBytes;
    }

    int pageCount() {
        return pageCount;
    }

    String status() {
        return status;
    }

    String outcome() {
        return outcome;
    }

    Instant createdAt() {
        return createdAt;
    }

    short resultFormatVersion() {
        return resultFormatVersion;
    }

    String result() {
        return result;
    }

    String reviewStatus() {
        return reviewStatus;
    }

    int reviewVersion() {
        return reviewVersion;
    }
}
