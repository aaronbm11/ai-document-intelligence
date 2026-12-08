package com.docintel.document.api;

import static com.docintel.document.PipelineFixtures.CLASSIFICATION_METADATA;
import static com.docintel.document.PipelineFixtures.EXTRACTION_METADATA;
import static com.docintel.document.PipelineFixtures.INVOICE_REASON;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentPipelineProperties;
import com.docintel.document.DocumentService;
import com.docintel.document.InMemoryDocumentRepository;
import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.ClassifierOutput;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import com.docintel.review.ReviewService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fakes del pipeline de los tests de la API. El contexto de Spring de {@code @WebMvcTest} se reutiliza entre tests, así
 * que el {@link DocumentPipeline} del contexto no guarda los fakes: en cada petición delega en los fakes actuales de
 * este soporte, que {@link #reset()} recrea en cada {@code @BeforeEach}. Por defecto montan «la factura completa».
 * El {@link DocumentService} de la API de prueba guarda en un {@link InMemoryDocumentRepository}, que {@link #reset()}
 * también vacía, con sus revisiones, así que cada test empieza sin documentos. Ningún test llama a un LLM real.
 */
public final class PipelineFakes {

    private FakeDocumentClassifier classifier;
    private FakeDocumentExtractor extractor;
    private FakeOcrEngine ocr;
    private final InMemoryDocumentRepository repository = new InMemoryDocumentRepository();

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
        repository.clear();
    }

    /** Pipeline real (procesado real con los límites dados) que delega en los fakes actuales. */
    public DocumentPipeline pipeline(ProcessingProperties processing) {
        return new DocumentPipeline(
                new PdfTextExtractor(processing, request -> ocr.recognize(request)),
                new CurrentClassifier(),
                new CurrentExtractor(),
                DocumentPipelineProperties.defaults());
    }

    /** Delega en el clasificador actual, también su modelo. */
    private final class CurrentClassifier implements DocumentClassifier {

        @Override
        public ClassifierOutput classify(Map<Integer, String> pageTexts) {
            return classifier.classify(pageTexts);
        }

        @Override
        public Optional<LlmModel> model() {
            return classifier.model();
        }
    }

    /** Delega en el extractor actual, también su modelo. */
    private final class CurrentExtractor implements DocumentExtractor {

        @Override
        public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
            return extractor.extract(type, pageTexts);
        }

        @Override
        public Optional<LlmModel> model() {
            return extractor.model();
        }
    }

    /**
     * {@link DocumentService} de la API de prueba: el pipeline de {@link #pipeline(ProcessingProperties)}, el
     * repositorio en memoria de este soporte, un reloj fijo y ids aleatorios.
     */
    public DocumentService service(ProcessingProperties processing) {
        return new DocumentService(pipeline(processing), repository,
                Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC), UUID::randomUUID);
    }

    /**
     * {@link ReviewService} de la API de prueba, sobre los mismos documentos y con el reloj fijo de la spec
     * {@code document-review}.
     */
    public ReviewService reviewService() {
        return new ReviewService(repository.reviews(),
                Clock.fixed(Instant.parse("2026-12-09T09:30:00.123456789Z"), ZoneOffset.UTC));
    }

    public InMemoryDocumentRepository repository() {
        return repository;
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
