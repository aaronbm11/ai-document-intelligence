package com.docintel.document.api;

import static com.docintel.document.PipelineFixtures.CLASSIFICATION_METADATA;
import static com.docintel.document.PipelineFixtures.EXTRACTION_METADATA;
import static com.docintel.document.PipelineFixtures.INVOICE_REASON;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentPipelineProperties;
import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import java.util.List;

/**
 * Fakes del pipeline de los tests de la API. El contexto de Spring de {@code @WebMvcTest} se reutiliza entre tests, así
 * que el {@link DocumentPipeline} del contexto no guarda los fakes: en cada petición delega en los fakes actuales de
 * este soporte, que {@link #reset()} recrea en cada {@code @BeforeEach}. Por defecto montan «la factura completa».
 * Ningún test llama a un LLM real.
 */
public final class PipelineFakes {

    private FakeDocumentClassifier classifier;
    private FakeDocumentExtractor extractor;
    private FakeOcrEngine ocr;

    public PipelineFakes() {
        reset();
    }

    /** Fakes nuevos con «la factura completa» y el OCR falso respondiendo {@code UNAVAILABLE}. */
    public void reset() {
        classifier = FakeDocumentClassifier.returning(List.of(DocumentType.INVOICE), INVOICE_REASON)
                .withMetadata(CLASSIFICATION_METADATA);
        extractor = FakeDocumentExtractor.fromFixture(RawFixtures.INVOICE_F_2026_001)
                .withMetadata(EXTRACTION_METADATA);
        ocr = PipelineFixtures.unavailableOcr();
    }

    /** Pipeline real (procesado real con los límites dados) que delega en los fakes actuales. */
    public DocumentPipeline pipeline(ProcessingProperties processing) {
        return new DocumentPipeline(
                new PdfTextExtractor(processing, request -> ocr.recognize(request)),
                pageTexts -> classifier.classify(pageTexts),
                (type, pageTexts) -> extractor.extract(type, pageTexts),
                DocumentPipelineProperties.defaults());
    }

    public void ocr(FakeOcrEngine value) {
        ocr = value;
    }

    public FakeDocumentClassifier classifier() {
        return classifier;
    }

    public void classifier(FakeDocumentClassifier value) {
        classifier = value;
    }

    public FakeDocumentExtractor extractor() {
        return extractor;
    }

    public void extractor(FakeDocumentExtractor value) {
        extractor = value;
    }
}
