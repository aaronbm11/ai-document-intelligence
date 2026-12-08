package com.docintel.document;

import com.docintel.extraction.DocumentType;
import com.docintel.review.ReviewStatus;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Documento de la lista, sin su resultado ni su PDF.
 *
 * @param id id, no nulo
 * @param fileName nombre original, o {@code null}
 * @param createdAt fecha en que se guardó, no nula
 * @param pageCount número de páginas
 * @param status estado del procesado, no nulo
 * @param outcome resultado del procesado, no nulo
 * @param documentType tipo extraído, {@code UNSUPPORTED} o {@code null} (ambiguo o sin texto)
 * @param reviewStatus estado de la revisión, no nulo
 * @param calls llamadas al LLM que procesaron el documento, en orden; vacía si no hubo ninguna
 */
public record DocumentSummary(UUID id, String fileName, Instant createdAt, int pageCount, DocumentStatus status,
        PipelineOutcome outcome, DocumentType documentType, ReviewStatus reviewStatus, List<LlmCallSummary> calls) {

    public DocumentSummary {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(reviewStatus, "reviewStatus");
        calls = List.copyOf(calls);
    }
}
