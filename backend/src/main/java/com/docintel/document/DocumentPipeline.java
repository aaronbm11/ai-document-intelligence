package com.docintel.document;

import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.ClassifierOutput;
import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionOutcome;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.ExtractionService;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RoutingDecision;
import com.docintel.processing.PdfProcessingOutcome;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessingWarning;
import com.docintel.processing.WarningCode;
import com.docintel.validation.DeliveryNoteValidator;
import com.docintel.validation.InvoiceValidator;
import com.docintel.validation.ValidationReport;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lleva un PDF por el flujo completo, sin dependencias de Spring: procesado del fichero, clasificación con un extracto,
 * enrutado, extracción y validación con el texto completo.
 *
 * <ul>
 *   <li>Un PDF rechazado o sin texto en ninguna página no llega al LLM.
 *   <li>{@code UNSUPPORTED} y las clasificaciones ambiguas no se extraen.
 *   <li>Una {@link ExtractionFailedException} del clasificador o del extractor se devuelve como
 *       {@link PipelineResult.Failed}; cualquier otra excepción se propaga sin cambios.
 * </ul>
 *
 * <p>Registra una línea de log por documento con el resultado, los códigos y los totales de tokens y coste; nunca el
 * texto de las páginas, citas, valores extraídos, el motivo de la clasificación, el nombre del fichero ni trazas.
 */
public final class DocumentPipeline {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentPipeline.class);

    private final PdfTextExtractor pdfTextExtractor;
    private final DocumentClassifier classifier;
    private final ExtractionService extractionService;
    private final DocumentPipelineProperties properties;
    private final InvoiceValidator invoiceValidator = new InvoiceValidator();
    private final DeliveryNoteValidator deliveryNoteValidator = new DeliveryNoteValidator();

    public DocumentPipeline(PdfTextExtractor pdfTextExtractor, DocumentClassifier classifier,
            DocumentExtractor extractor, DocumentPipelineProperties properties) {
        this.pdfTextExtractor = Objects.requireNonNull(pdfTextExtractor, "pdfTextExtractor");
        this.classifier = Objects.requireNonNull(classifier, "classifier");
        this.extractionService = new ExtractionService(Objects.requireNonNull(extractor, "extractor"));
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    /**
     * Procesa el contenido de un fichero.
     *
     * @param content contenido del fichero, no nulo
     * @param fileName nombre original (informativo, puede ser nulo); no va al log
     */
    public PipelineResult process(byte[] content, String fileName) {
        PdfProcessingOutcome processed = pdfTextExtractor.process(content, fileName);
        if (processed instanceof PdfProcessingOutcome.Rejected rejected) {
            LOG.info("Documento rechazado: código={}", rejected.code());
            return new PipelineResult.Rejected(rejected.code(), rejected.message());
        }
        ProcessedDocument document = ((PdfProcessingOutcome.Processed) processed).document();
        if (hasWarning(document, WarningCode.NO_TEXT_IN_DOCUMENT)) {
            return completed(new PipelineResult.Completed(PipelineOutcome.NO_TEXT, DocumentStatus.NEEDS_REVIEW,
                    document, Optional.empty(), Optional.empty(), Optional.empty(), LlmUsage.none()));
        }

        List<LlmCall> calls = new ArrayList<>();
        ClassificationResult classification;
        try {
            ClassifierOutput output = classifier.classify(ClassificationExcerpt.of(document, properties));
            if (output == null) {
                throw new IllegalStateException("el clasificador devolvió una salida nula");
            }
            output.metadata().ifPresent(metadata -> calls.add(new LlmCall(PipelineStage.CLASSIFICATION, metadata)));
            classification = output.classification();
        } catch (ExtractionFailedException e) {
            return failed(PipelineStage.CLASSIFICATION, e, calls);
        }

        Map<Integer, String> pageTexts = document.pageTexts();
        ExtractionOutcome outcome;
        try {
            outcome = extractionService.process(classification, pageTexts);
        } catch (ExtractionFailedException e) {
            return failed(PipelineStage.EXTRACTION, e, calls);
        }

        PipelineResult.Completed completed = switch (outcome.decision()) {
            case RoutingDecision.Extract extract -> {
                ExtractionResult extraction = outcome.extraction().orElseThrow();
                extraction.metadata().ifPresent(metadata -> calls.add(new LlmCall(PipelineStage.EXTRACTION, metadata)));
                ValidationReport validation = validate(extraction, pageTexts);
                yield new PipelineResult.Completed(PipelineOutcome.EXTRACTED,
                        PipelineResult.Completed.statusOf(validation.decision()), document,
                        Optional.of(classification), Optional.of(extraction), Optional.of(validation),
                        new LlmUsage(calls));
            }
            case RoutingDecision.Unsupported unsupported -> new PipelineResult.Completed(
                    PipelineOutcome.UNSUPPORTED, DocumentStatus.UNSUPPORTED, document, Optional.of(classification),
                    Optional.empty(), Optional.empty(), new LlmUsage(calls));
            case RoutingDecision.NeedsReview needsReview -> new PipelineResult.Completed(
                    PipelineOutcome.AMBIGUOUS, DocumentStatus.NEEDS_REVIEW, document, Optional.of(classification),
                    Optional.empty(), Optional.empty(), new LlmUsage(calls));
        };
        return completed(completed);
    }

    private ValidationReport validate(ExtractionResult extraction, Map<Integer, String> pageTexts) {
        return switch (extraction) {
            case InvoiceExtraction invoice -> invoiceValidator.validate(invoice, pageTexts);
            case DeliveryNoteExtraction note -> deliveryNoteValidator.validate(note, pageTexts);
        };
    }

    private static boolean hasWarning(ProcessedDocument document, WarningCode code) {
        return document.warnings().stream().anyMatch(warning -> warning.code() == code);
    }

    private static PipelineResult.Completed completed(PipelineResult.Completed result) {
        LlmUsage usage = result.usage();
        LOG.info("Documento procesado: resultado={}, estado={}, tipo={}, páginas={}, páginas con OCR={}, avisos={},"
                        + " llamadas al LLM={}, tokens de entrada={}, tokens de salida={}, latencia del LLM={} ms,"
                        + " coste estimado={} USD",
                result.outcome(), result.status(),
                result.extraction().map(ExtractionResult::type).orElse(null),
                result.processing().metadata().pageCount(), result.processing().metadata().ocrPages().size(),
                result.processing().warnings().stream().map(ProcessingWarning::code).toList(),
                usage.calls().size(), usage.totalInputTokens(), usage.totalOutputTokens(),
                usage.totalLatencyMillis(), plain(usage.totalEstimatedCostUsd()));
        return result;
    }

    private static PipelineResult.Failed failed(PipelineStage stage, ExtractionFailedException failure,
            List<LlmCall> calls) {
        failure.metadata().ifPresent(metadata -> calls.add(new LlmCall(stage, metadata)));
        LlmUsage usage = new LlmUsage(calls);
        LOG.warn("Documento fallido: etapa={}, motivo={}, reintentable={}, llamadas al LLM={}, tokens de entrada={},"
                        + " tokens de salida={}, coste estimado={} USD",
                stage, failure.reason(), failure.reason().retryable(), usage.calls().size(),
                usage.totalInputTokens(), usage.totalOutputTokens(), plain(usage.totalEstimatedCostUsd()));
        return new PipelineResult.Failed(stage, failure.reason(), failure.getMessage(), usage);
    }

    /** Coste sin notación científica ni ceros finales; {@code null} si no se conoce. */
    private static String plain(BigDecimal cost) {
        return cost == null ? null : cost.stripTrailingZeros().toPlainString();
    }
}
