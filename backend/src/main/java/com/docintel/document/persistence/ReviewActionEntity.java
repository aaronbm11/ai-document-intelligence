package com.docintel.document.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Fila de {@code review_action}: una acción de revisión y la versión del documento que deja. Solo se inserta; nunca se
 * modifica ni se borra.
 */
@Entity
@Table(name = "review_action")
@IdClass(ReviewActionEntity.Key.class)
class ReviewActionEntity {

    /** Clave primaria: documento y versión. */
    record Key(UUID documentId, Integer version) {}

    @Id
    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Id
    @Column(name = "version", nullable = false)
    private Integer version;

    @Column(name = "type", nullable = false, length = 20)
    private String type;

    @Column(name = "reviewer", nullable = false)
    private String reviewer;

    @Column(name = "reason")
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JSON ya serializado por {@link ChangesJsonCodec}; {@code null} si no es una corrección. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "changes")
    private String changes;

    protected ReviewActionEntity() {}

    ReviewActionEntity(UUID documentId, int version, String type, String reviewer, String reason, Instant createdAt,
            String changes) {
        this.documentId = documentId;
        this.version = version;
        this.type = type;
        this.reviewer = reviewer;
        this.reason = reason;
        this.createdAt = createdAt;
        this.changes = changes;
    }

    int version() {
        return version;
    }

    String type() {
        return type;
    }

    String reviewer() {
        return reviewer;
    }

    String reason() {
        return reason;
    }

    Instant createdAt() {
        return createdAt;
    }

    String changes() {
        return changes;
    }
}
