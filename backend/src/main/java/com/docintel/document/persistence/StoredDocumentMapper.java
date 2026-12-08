package com.docintel.document.persistence;

import com.docintel.document.LlmCall;
import com.docintel.document.LlmUsage;
import com.docintel.document.PipelineResult;
import com.docintel.document.PipelineStage;
import com.docintel.document.StoredDocument;
import com.docintel.extraction.ExtractionMetadata;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Reconstruye un {@link StoredDocument} a partir de su fila de {@code document} y sus filas de {@code llm_call}. Se usa
 * dentro de la transacción de lectura de {@link JpaDocumentRepository} o de {@link JpaReviewRepository}.
 */
@Component
class StoredDocumentMapper {

    private final LlmCallEntityRepository calls;
    private final ResultJsonCodec codec = new ResultJsonCodec();

    StoredDocumentMapper(LlmCallEntityRepository calls) {
        this.calls = Objects.requireNonNull(calls, "calls");
    }

    StoredDocument toStored(DocumentEntity entity) {
        LlmUsage usage = new LlmUsage(calls.findByDocumentIdOrderByPositionAsc(entity.id()).stream()
                .map(call -> new LlmCall(PipelineStage.valueOf(call.stage()), new ExtractionMetadata(
                        call.provider(), call.model(), call.promptVersion(), call.inputTokens(),
                        call.outputTokens(), call.latencyMillis(), call.estimatedCostUsd())))
                .toList());
        PipelineResult.Completed result = codec.read(entity.resultFormatVersion(), entity.result(),
                entity.fileName(), entity.sizeBytes(), entity.pageCount(), entity.outcome(), entity.status(), usage);
        return new StoredDocument(entity.id(), entity.sha256(), entity.createdAt(), result);
    }
}
