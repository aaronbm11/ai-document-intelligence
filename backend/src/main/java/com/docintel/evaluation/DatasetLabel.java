package com.docintel.evaluation;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionResult;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Etiqueta de un documento del dataset: la verdad de referencia. La coherencia interna la comprueba
 * {@link DatasetReader} al cargarla.
 *
 * @param extraction resultado normalizado esperado ({@code InvoiceExtraction} o {@code DeliveryNoteExtraction}); vacío
 *     en los no soportados
 */
public record DatasetLabel(
        String id,
        DocumentType expectedType,
        int pageCount,
        boolean scanned,
        String layout,
        List<String> tags,
        ExpectedDecision expectedDecision,
        List<ExpectedFinding> expectedFindings,
        Optional<ExtractionResult> extraction) {

    public DatasetLabel {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(expectedType, "expectedType");
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(expectedDecision, "expectedDecision");
        Objects.requireNonNull(extraction, "extraction");
        tags = List.copyOf(tags);
        expectedFindings = List.copyOf(expectedFindings);
    }

    /** Líneas de la extracción esperada (0 en los no soportados). */
    public int lineCount() {
        return extraction.map(result -> switch (result) {
            case com.docintel.extraction.InvoiceExtraction invoice -> invoice.lines().size();
            case com.docintel.extraction.DeliveryNoteExtraction note -> note.lines().size();
        }).orElse(0);
    }
}
