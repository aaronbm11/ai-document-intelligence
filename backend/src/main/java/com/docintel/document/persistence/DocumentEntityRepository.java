package com.docintel.document.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Consultas de Spring Data sobre {@code document}. Solo se usa para leer; la escritura la hace {@link DocumentWriter}. */
interface DocumentEntityRepository extends JpaRepository<DocumentEntity, UUID> {

    Optional<DocumentEntity> findBySha256(String sha256);
}
