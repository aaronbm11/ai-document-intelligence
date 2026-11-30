package com.docintel.extraction;

import java.util.List;
import java.util.Optional;

/** Resultado normalizado de una extracción: factura o albarán, con sus incidencias de formato y metadatos opcionales. */
public sealed interface ExtractionResult permits InvoiceExtraction, DeliveryNoteExtraction {

    DocumentType type();

    List<FormatIssue> formatIssues();

    Optional<ExtractionMetadata> metadata();

    /** Copia del resultado con los metadatos indicados. */
    ExtractionResult withMetadata(ExtractionMetadata metadata);
}
