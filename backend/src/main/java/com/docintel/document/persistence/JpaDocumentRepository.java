package com.docintel.document.persistence;

import com.docintel.document.DocumentRepository;
import com.docintel.document.DuplicateDocumentException;
import com.docintel.document.LlmCall;
import com.docintel.document.LlmUsage;
import com.docintel.document.NewDocument;
import com.docintel.document.PipelineResult;
import com.docintel.document.PipelineStage;
import com.docintel.document.StoredDocument;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionMetadata;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementación del puerto {@link DocumentRepository} con JPA sobre PostgreSQL.
 *
 * <ul>
 *   <li>{@link #save} delega en {@link DocumentWriter#insert}, la única transacción de escritura. Al volver del proxy
 *       transaccional (ya deshecha la transacción), busca en la cadena de causas una
 *       {@link ConstraintViolationException} de Hibernate con la restricción {@code uk_document_sha256} y solo entonces
 *       lanza {@link DuplicateDocumentException}; cualquier otra excepción se relanza sin cambios.
 *   <li>Las búsquedas usan transacciones cortas de solo lectura y nunca leen {@code document_content}.
 * </ul>
 *
 * <p>Es un {@code @Component} sin {@code @Repository}, para que la traducción de excepciones de Spring no envuelva nada
 * sin control.
 */
@Component
public class JpaDocumentRepository implements DocumentRepository {

    static final String SHA256_CONSTRAINT = "uk_document_sha256";

    private final DocumentEntityRepository documents;
    private final LlmCallEntityRepository calls;
    private final DocumentWriter writer;
    private final ResultJsonCodec codec = new ResultJsonCodec();

    JpaDocumentRepository(DocumentEntityRepository documents, LlmCallEntityRepository calls, DocumentWriter writer) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.writer = Objects.requireNonNull(writer, "writer");
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredDocument> findById(UUID id) {
        return documents.findById(id).map(this::toStored);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredDocument> findBySha256(String sha256) {
        return documents.findBySha256(sha256).map(this::toStored);
    }

    @Override
    public void save(NewDocument document) {
        PipelineResult.Completed result = document.result();
        DocumentEntity entity = new DocumentEntity(document.id(), document.sha256(),
                result.processing().metadata().fileName(), result.processing().metadata().sizeBytes(),
                result.processing().metadata().pageCount(), result.status().name(), result.outcome().name(),
                documentType(result), document.createdAt(), ResultJsonCodec.FORMAT_VERSION, codec.write(result));
        List<LlmCallEntity> callEntities = new ArrayList<>();
        List<LlmCall> usage = result.usage().calls();
        for (int position = 0; position < usage.size(); position++) {
            LlmCall call = usage.get(position);
            ExtractionMetadata metadata = call.metadata();
            callEntities.add(new LlmCallEntity(document.id(), (short) position, call.stage().name(),
                    metadata.provider(), metadata.model(), metadata.promptVersion(), metadata.inputTokens(),
                    metadata.outputTokens(), metadata.latencyMillis(), metadata.estimatedCostUsd()));
        }
        try {
            writer.insert(entity, new DocumentContentEntity(document.id(), document.content()), callEntities);
        } catch (RuntimeException e) {
            if (violates(e, SHA256_CONSTRAINT)) {
                throw new DuplicateDocumentException(document.sha256());
            }
            throw e;
        }
    }

    private StoredDocument toStored(DocumentEntity entity) {
        LlmUsage usage = new LlmUsage(calls.findByDocumentIdOrderByPositionAsc(entity.id()).stream()
                .map(call -> new LlmCall(PipelineStage.valueOf(call.stage()), new ExtractionMetadata(
                        call.provider(), call.model(), call.promptVersion(), call.inputTokens(),
                        call.outputTokens(), call.latencyMillis(), call.estimatedCostUsd())))
                .toList());
        PipelineResult.Completed result = codec.read(entity.resultFormatVersion(), entity.result(),
                entity.fileName(), entity.sizeBytes(), entity.pageCount(), entity.outcome(), entity.status(), usage);
        return new StoredDocument(entity.id(), entity.sha256(), entity.createdAt(), result);
    }

    /** {@code document_type}: tipo extraído, {@code UNSUPPORTED} o {@code null} (ambiguo o sin texto). */
    private static String documentType(PipelineResult.Completed result) {
        return switch (result.outcome()) {
            case EXTRACTED -> result.extraction().orElseThrow().type().name();
            case UNSUPPORTED -> DocumentType.UNSUPPORTED.name();
            case AMBIGUOUS, NO_TEXT -> null;
        };
    }

    /** ¿Alguna causa es una violación de la restricción indicada (sin distinguir mayúsculas)? */
    static boolean violates(Throwable error, String constraint) {
        for (Throwable cause = error; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null
                    && violation.getConstraintName().toLowerCase(Locale.ROOT).equals(constraint)) {
                return true;
            }
        }
        return false;
    }
}
