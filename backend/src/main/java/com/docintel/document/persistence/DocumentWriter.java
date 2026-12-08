package com.docintel.document.persistence;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Única escritura de la persistencia: inserta el documento, su contenido y sus llamadas al LLM en una sola transacción
 * corta, con {@link EntityManager#persist} (nunca {@code merge}: un id repetido es una violación de la clave primaria,
 * no una actualización) y {@link EntityManager#flush} dentro de la transacción, para que una violación de
 * {@code uk_document_sha256} salte aquí y la transacción se deshaga entera.
 */
@Component
class DocumentWriter {

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional
    public void insert(DocumentEntity document, DocumentContentEntity content, List<LlmCallEntity> calls) {
        entityManager.persist(document);
        entityManager.persist(content);
        entityManager.flush();
        for (LlmCallEntity call : calls) {
            entityManager.persist(call);
        }
        entityManager.flush();
    }
}
