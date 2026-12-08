package com.docintel.document.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Consultas de Spring Data sobre {@code review_action}. */
interface ReviewActionEntityRepository extends JpaRepository<ReviewActionEntity, ReviewActionEntity.Key> {

    List<ReviewActionEntity> findByDocumentIdAndVersionLessThanEqualOrderByVersionAsc(UUID documentId,
            Integer version);
}
