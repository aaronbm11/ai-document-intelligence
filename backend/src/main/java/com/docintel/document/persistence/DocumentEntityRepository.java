package com.docintel.document.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * Consultas de Spring Data sobre {@code document}. Los documentos los inserta {@link DocumentWriter}; aquí solo se
 * modifica el estado de su revisión.
 */
interface DocumentEntityRepository extends JpaRepository<DocumentEntity, UUID> {

    Optional<DocumentEntity> findBySha256(String sha256);

    /** Página de la lista, solo con las columnas de {@link DocumentSummaryRow}. */
    Page<DocumentSummaryRow> findAllBy(Pageable pageable);

    /** Página de la lista con ese estado de revisión, solo con las columnas de {@link DocumentSummaryRow}. */
    Page<DocumentSummaryRow> findByReviewStatus(String reviewStatus, Pageable pageable);

    /** Nombre original y PDF, sin leer {@code result}. */
    @Query("""
            select new com.docintel.document.persistence.DocumentContentRow(d.fileName, c.content)
            from DocumentEntity d join DocumentContentEntity c on c.documentId = d.id
            where d.id = :id""")
    Optional<DocumentContentRow> findContent(UUID id);

    /** Cambia el estado y la versión de la revisión si la guardada es la esperada; devuelve las filas cambiadas. */
    @Modifying
    @Query("""
            update DocumentEntity d set d.reviewStatus = :status, d.reviewVersion = :newVersion
            where d.id = :id and d.reviewVersion = :expectedVersion""")
    int updateReview(UUID id, int expectedVersion, int newVersion, String status);
}
