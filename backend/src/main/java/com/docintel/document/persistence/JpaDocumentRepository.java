package com.docintel.document.persistence;

import com.docintel.document.DocumentContent;
import com.docintel.document.DocumentPage;
import com.docintel.document.DocumentRepository;
import com.docintel.document.DocumentStatus;
import com.docintel.document.DocumentSummary;
import com.docintel.document.DuplicateDocumentException;
import com.docintel.document.LlmCall;
import com.docintel.document.LlmCallSummary;
import com.docintel.document.NewDocument;
import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineResult;
import com.docintel.document.PipelineStage;
import com.docintel.document.StoredDocument;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.review.ReviewStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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
 *   <li>{@link #list} ejecuta 3 sentencias como máximo, sea cual sea el tamaño de la página: los documentos, el total
 *       (que Spring Data se ahorra si lo puede deducir) y las llamadas al LLM de todos ellos. Ni ella ni
 *       {@link #findContent} leen {@code result}.
 * </ul>
 *
 * <p>Es un {@code @Component} sin {@code @Repository}, para que la traducción de excepciones de Spring no envuelva nada
 * sin control.
 */
@Component
public class JpaDocumentRepository implements DocumentRepository {

    static final String SHA256_CONSTRAINT = "uk_document_sha256";

    /** Orden fijo de la lista: los más recientes primero y, a igualdad, por id. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));

    private final DocumentEntityRepository documents;
    private final LlmCallEntityRepository calls;
    private final DocumentWriter writer;
    private final StoredDocumentMapper mapper;
    private final ResultJsonCodec codec = new ResultJsonCodec();

    JpaDocumentRepository(DocumentEntityRepository documents, LlmCallEntityRepository calls, DocumentWriter writer,
            StoredDocumentMapper mapper) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.writer = Objects.requireNonNull(writer, "writer");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredDocument> findById(UUID id) {
        return documents.findById(id).map(mapper::toStored);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredDocument> findBySha256(String sha256) {
        return documents.findBySha256(sha256).map(mapper::toStored);
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentPage list(Optional<ReviewStatus> reviewStatus, int page, int size) {
        PageRequest request = PageRequest.of(page, size, NEWEST_FIRST);
        Page<DocumentSummaryRow> rows = reviewStatus
                .map(status -> documents.findByReviewStatus(status.name(), request))
                .orElseGet(() -> documents.findAllBy(request));
        Map<UUID, List<LlmCallSummary>> callsById = callsOf(rows.map(DocumentSummaryRow::id).getContent());
        List<DocumentSummary> items = rows.getContent().stream()
                .map(row -> new DocumentSummary(row.id(), row.fileName(), row.createdAt(), row.pageCount(),
                        DocumentStatus.valueOf(row.status()), PipelineOutcome.valueOf(row.outcome()),
                        row.documentType() == null ? null : DocumentType.valueOf(row.documentType()),
                        ReviewStatus.valueOf(row.reviewStatus()), callsById.getOrDefault(row.id(), List.of())))
                .toList();
        return new DocumentPage(items, page, size, rows.getTotalElements());
    }

    /** Llamadas de cada documento, en orden de posición; sin documentos, no ejecuta ninguna consulta. */
    private Map<UUID, List<LlmCallSummary>> callsOf(List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return calls.findByDocumentIdInOrderByDocumentIdAscPositionAsc(ids).stream()
                .collect(Collectors.groupingBy(LlmCallRow::documentId, Collectors.mapping(
                        call -> new LlmCallSummary(PipelineStage.valueOf(call.stage()), call.provider(), call.model()),
                        Collectors.toList())));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DocumentContent> findContent(UUID id) {
        return documents.findContent(id).map(row -> new DocumentContent(row.fileName(), row.content()));
    }

    @Override
    public void save(NewDocument document) {
        PipelineResult.Completed result = document.result();
        DocumentEntity entity = new DocumentEntity(document.id(), document.sha256(),
                result.processing().metadata().fileName(), result.processing().metadata().sizeBytes(),
                result.processing().metadata().pageCount(), result.status().name(), result.outcome().name(),
                documentType(result), document.createdAt(), ResultJsonCodec.FORMAT_VERSION, codec.write(result),
                ReviewStatus.initial(result.status() == DocumentStatus.NEEDS_REVIEW).name());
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
