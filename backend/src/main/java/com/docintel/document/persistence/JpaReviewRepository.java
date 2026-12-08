package com.docintel.document.persistence;

import com.docintel.document.PipelineResult;
import com.docintel.review.ReviewAction;
import com.docintel.review.ReviewActionType;
import com.docintel.review.ReviewRecord;
import com.docintel.review.ReviewRepository;
import com.docintel.review.ReviewStatus;
import com.docintel.review.ReviewVersionConflictException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementación del puerto {@link ReviewRepository} con JPA sobre PostgreSQL.
 *
 * <ul>
 *   <li>{@link #find} lee la fila del documento y después solo las acciones hasta la versión de esa fila: una acción
 *       guardada entre las dos consultas no mezcla dos estados.
 *   <li>{@link #append} hace, en una transacción corta, un {@code UPDATE} condicionado a la versión esperada y el
 *       {@code INSERT} de la acción. El {@code UPDATE} bloquea la fila, así que dos acciones simultáneas se ponen en
 *       cola y la segunda no actualiza nada. Como el conflicto se detecta antes del {@code INSERT}, PostgreSQL no
 *       escribe en su log una fila rechazada, con el nombre y el motivo.
 * </ul>
 *
 * <p>Nunca modifica {@code document.result}.
 */
@Component
public class JpaReviewRepository implements ReviewRepository {

    private final DocumentEntityRepository documents;
    private final ReviewActionEntityRepository actions;
    private final StoredDocumentMapper mapper;
    private final ChangesJsonCodec codec = new ChangesJsonCodec();

    @PersistenceContext
    private EntityManager entityManager;

    JpaReviewRepository(DocumentEntityRepository documents, ReviewActionEntityRepository actions,
            StoredDocumentMapper mapper) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.actions = Objects.requireNonNull(actions, "actions");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ReviewRecord> find(UUID id) {
        return documents.findById(id).map(this::toRecord);
    }

    @Override
    @Transactional
    public void append(UUID id, int expectedVersion, ReviewAction action, ReviewStatus newStatus) {
        if (action.version() != expectedVersion + 1) {
            throw new IllegalArgumentException("la acción debe dejar la versión siguiente a la esperada");
        }
        if (documents.updateReview(id, expectedVersion, action.version(), newStatus.name()) == 0) {
            throw new ReviewVersionConflictException();
        }
        String changes = action.type() == ReviewActionType.CORRECTION ? codec.write(action.changes()) : null;
        entityManager.persist(new ReviewActionEntity(id, action.version(), action.type().name(), action.reviewer(),
                action.reason(), action.createdAt(), changes));
        entityManager.flush();
    }

    private ReviewRecord toRecord(DocumentEntity entity) {
        PipelineResult.Completed result = mapper.toStored(entity).result();
        List<ReviewAction> history = actions.findByDocumentIdAndVersionLessThanEqualOrderByVersionAsc(entity.id(),
                        entity.reviewVersion()).stream()
                .map(action -> new ReviewAction(action.version(), ReviewActionType.valueOf(action.type()),
                        action.reviewer(), action.reason(), action.createdAt(),
                        action.changes() == null ? List.of() : codec.read(action.changes())))
                .toList();
        return new ReviewRecord(entity.id(), result.extraction(), result.validation(),
                result.processing().pageTexts(), ReviewStatus.valueOf(entity.reviewStatus()), entity.reviewVersion(),
                history);
    }
}
