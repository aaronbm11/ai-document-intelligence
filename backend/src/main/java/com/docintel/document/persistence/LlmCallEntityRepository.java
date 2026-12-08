package com.docintel.document.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Consultas de Spring Data sobre {@code llm_call}. */
interface LlmCallEntityRepository extends JpaRepository<LlmCallEntity, Long> {

    List<LlmCallEntity> findByDocumentIdOrderByPositionAsc(UUID documentId);

    /** Llamadas de varios documentos en una sola consulta, solo con las columnas de {@link LlmCallRow}. */
    List<LlmCallRow> findByDocumentIdInOrderByDocumentIdAscPositionAsc(Collection<UUID> documentIds);
}
