package com.docintel.document;

import static com.docintel.document.PipelineFixtures.CLASSIFICATION_METADATA;
import static com.docintel.document.PipelineFixtures.EXTRACTION_METADATA;
import static com.docintel.document.PipelineFixtures.INVOICE_REASON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.ProcessingWarning;
import com.docintel.processing.RejectionCode;
import com.docintel.processing.TestPdfs;
import com.docintel.processing.TextSource;
import com.docintel.processing.WarningCode;
import com.docintel.validation.DeliveryNoteValidator;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import com.docintel.validation.ValidationDecision;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.node.ObjectNode;

/**
 * Flujo completo sin Spring: procesado real de PDF generados, OCR falso, clasificador y extractor falsos. Ningún test
 * llama a un LLM real.
 */
class DocumentPipelineTest {

    private final FakeDocumentClassifier invoiceClassifier =
            FakeDocumentClassifier.returning(List.of(DocumentType.INVOICE), INVOICE_REASON);

    private static FakeDocumentExtractor invoiceExtractor() {
        return FakeDocumentExtractor.fromFixture(RawFixtures.INVOICE_F_2026_001);
    }

    private static PipelineResult.Completed completed(PipelineResult result) {
        assertThat(result).isInstanceOf(PipelineResult.Completed.class);
        return (PipelineResult.Completed) result;
    }

    private static PipelineResult.Failed failed(PipelineResult result) {
        assertThat(result).isInstanceOf(PipelineResult.Failed.class);
        return (PipelineResult.Failed) result;
    }

    private static ExtractionFailedException failure(ExtractionFailureReason reason, ExtractionMetadata metadata) {
        return new ExtractionFailedException(reason, "fallo " + reason, metadata);
    }

    // Spec: document-pipeline / Requirement: Flujo completo de un documento / Scenario: Factura válida de principio a fin
    @Test
    void facturaValidaDePrincipioAFin() {
        FakeDocumentExtractor extractor = invoiceExtractor();

        PipelineResult.Completed result = completed(
                PipelineFixtures.pipeline(invoiceClassifier, extractor).process(PipelineFixtures.invoicePdf(),
                        "factura.pdf"));

        assertThat(result.outcome()).isEqualTo(PipelineOutcome.EXTRACTED);
        assertThat(result.status()).isEqualTo(DocumentStatus.VALID);
        assertThat(result.extraction()).hasValueSatisfying(extraction -> assertThat(extraction)
                .isInstanceOfSatisfying(InvoiceExtraction.class,
                        invoice -> assertThat(invoice.total().value()).isEqualByComparingTo("181.50")));
        assertThat(result.validation()).hasValueSatisfying(validation -> {
            assertThat(validation.decision()).isEqualTo(ValidationDecision.VALID);
            assertThat(validation.findings()).isEmpty();
        });
        assertThat(invoiceClassifier.invocationCount()).isEqualTo(1);
        assertThat(extractor.invocationCount()).isEqualTo(1);
        assertThat(extractor.invocations().getFirst().type()).isEqualTo(DocumentType.INVOICE);
        assertThat(extractor.invocations().getFirst().pageTexts()).isEqualTo(result.processing().pageTexts());
    }

    // Spec: document-pipeline / Requirement: Flujo completo de un documento / Scenario: Factura con total incoherente
    @Test
    void facturaConTotalIncoherente() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");

        PipelineResult.Completed result = completed(PipelineFixtures
                .pipeline(invoiceClassifier, new FakeDocumentExtractor(raw))
                .process(PipelineFixtures.invoicePdf(), "factura.pdf"));

        assertThat(result.outcome()).isEqualTo(PipelineOutcome.EXTRACTED);
        assertThat(result.status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(result.validation().orElseThrow().findings())
                .extracting(Finding::code, Finding::path)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(FindingCode.TOTAL_INCOHERENTE, "total"));
    }

    // Spec: document-pipeline / Requirement: Flujo completo de un documento / Scenario: Albarán validado con su validador
    @Test
    void albaranValidadoConSuValidador() {
        FakeDocumentExtractor extractor = FakeDocumentExtractor.fromFixture(RawFixtures.DELIVERY_NOTE_ALB_0457);

        PipelineResult.Completed result = completed(PipelineFixtures
                .pipeline(FakeDocumentClassifier.returning(DocumentType.DELIVERY_NOTE), extractor)
                .process(PipelineFixtures.deliveryNotePdf(), "albaran.pdf"));

        assertThat(result.outcome()).isEqualTo(PipelineOutcome.EXTRACTED);
        DeliveryNoteExtraction note = (DeliveryNoteExtraction) result.extraction().orElseThrow();
        assertThat(note.number().value()).isEqualTo("ALB-0457");
        assertThat(result.validation()).contains(
                new DeliveryNoteValidator().validate(note, result.processing().pageTexts()));
        assertThat(extractor.invocationCount()).isEqualTo(1);
        assertThat(extractor.invocations().getFirst().type()).isEqualTo(DocumentType.DELIVERY_NOTE);
    }

    // Spec: document-pipeline / Requirement: Flujo completo de un documento / Scenario: Cita en una página fuera del extracto
    @Test
    void citaEnUnaPaginaFueraDelExtracto() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "181,50", 3, "TOTAL 181,50");

        PipelineResult.Completed result = completed(PipelineFixtures
                .pipeline(invoiceClassifier, new FakeDocumentExtractor(raw))
                .process(TestPdfs.nativeText("FACTURA Nº F-2026/001", "Detalle de líneas", "TOTAL 181,50"),
                        "factura.pdf"));

        assertThat(invoiceClassifier.onlyInvocation().keySet()).containsExactly(1, 2);
        assertThat(result.validation().orElseThrow().findings())
                .noneMatch(finding -> finding.code() == FindingCode.SIN_RESPALDO && finding.path().equals("total"));
    }

    // Spec: document-pipeline / Requirement: PDF rechazado sin llamar al LLM / Scenario: Fichero que no es PDF
    @Test
    void ficheroQueNoEsPdf() {
        FakeDocumentExtractor extractor = invoiceExtractor();

        PipelineResult result = PipelineFixtures.pipeline(invoiceClassifier, extractor)
                .process(PipelineFixtures.zipLikeBytes(), "factura.pdf");

        assertThat(result).isInstanceOfSatisfying(PipelineResult.Rejected.class, rejected -> {
            assertThat(rejected.code()).isEqualTo(RejectionCode.NOT_A_PDF);
            assertThat(rejected.message()).isNotBlank();
        });
        assertThat(invoiceClassifier.invocationCount()).isZero();
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: document-pipeline / Requirement: PDF rechazado sin llamar al LLM / Scenario: PDF cifrado
    @Test
    void pdfCifrado() {
        byte[] encrypted = TestPdfs.builder().nativePage("FACTURA").buildEncrypted("secreta", "propietario");

        PipelineResult result = PipelineFixtures.pipeline(invoiceClassifier, invoiceExtractor())
                .process(encrypted, "factura.pdf");

        assertThat(result).isInstanceOfSatisfying(PipelineResult.Rejected.class,
                rejected -> assertThat(rejected.code()).isEqualTo(RejectionCode.ENCRYPTED));
        assertThat(invoiceClassifier.invocationCount()).isZero();
    }

    // Spec: document-pipeline / Requirement: Documento sin texto sin llamar al LLM / Scenario: Dos páginas en blanco
    @Test
    void dosPaginasEnBlanco() {
        FakeDocumentExtractor extractor = invoiceExtractor();

        PipelineResult.Completed result = completed(
                PipelineFixtures.pipeline(invoiceClassifier, extractor).process(TestPdfs.blank(2), "blanco.pdf"));

        assertThat(result.outcome()).isEqualTo(PipelineOutcome.NO_TEXT);
        assertThat(result.status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(result.classification()).isEmpty();
        assertThat(result.extraction()).isEmpty();
        assertThat(result.validation()).isEmpty();
        assertThat(result.processing().warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(WarningCode.OCR_UNAVAILABLE, 1),
                        org.assertj.core.groups.Tuple.tuple(WarningCode.OCR_UNAVAILABLE, 2),
                        org.assertj.core.groups.Tuple.tuple(WarningCode.NO_TEXT_IN_DOCUMENT, null));
        assertThat(result.usage().calls()).isEmpty();
        assertThat(result.usage().totalInputTokens()).isZero();
        assertThat(result.usage().totalOutputTokens()).isZero();
        assertThat(result.usage().totalLatencyMillis()).isZero();
        assertThat(result.usage().totalEstimatedCostUsd()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(invoiceClassifier.invocationCount()).isZero();
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: document-pipeline / Requirement: Extracto para la clasificación / Scenario: Primera página vacía
    @Test
    void primeraPaginaVacia() {
        FakeDocumentExtractor extractor = invoiceExtractor();
        byte[] pdf = TestPdfs.builder().blankPage().nativePage("FACTURA Nº F-2026/001")
                .nativePage("Detalle de líneas").nativePage("TOTAL 181,50").build();

        PipelineFixtures.pipeline(invoiceClassifier, extractor).process(pdf, "factura.pdf");

        assertThat(invoiceClassifier.onlyInvocation().keySet()).containsExactly(2, 3);
        assertThat(extractor.invocations().getFirst().pageTexts()).containsOnlyKeys(1, 2, 3, 4);
    }

    // Spec: document-pipeline / Requirement: Documentos no soportados y ambiguos / Scenario: Contrato no soportado
    @Test
    void contratoNoSoportado() {
        FakeDocumentExtractor extractor = invoiceExtractor();
        String reason = "Contrato de arrendamiento, no es factura ni albarán";

        PipelineResult.Completed result = completed(PipelineFixtures
                .pipeline(FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED), reason), extractor)
                .process(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), "contrato.pdf"));

        assertThat(result.outcome()).isEqualTo(PipelineOutcome.UNSUPPORTED);
        assertThat(result.status()).isEqualTo(DocumentStatus.UNSUPPORTED);
        assertThat(result.classification()).hasValueSatisfying(classification -> {
            assertThat(classification.candidates()).containsExactly(DocumentType.UNSUPPORTED);
            assertThat(classification.reason()).isEqualTo(reason);
        });
        assertThat(result.extraction()).isEmpty();
        assertThat(result.validation()).isEmpty();
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: document-pipeline / Requirement: Documentos no soportados y ambiguos / Scenario: Albarán-factura ambiguo
    @Test
    void albaranFacturaAmbiguo() {
        FakeDocumentExtractor extractor = invoiceExtractor();

        PipelineResult.Completed result = completed(PipelineFixtures
                .pipeline(FakeDocumentClassifier.returning(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE),
                        extractor)
                .process(TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77"), "dudoso.pdf"));

        assertThat(result.outcome()).isEqualTo(PipelineOutcome.AMBIGUOUS);
        assertThat(result.status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(result.classification().orElseThrow().candidates())
                .containsExactly(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE);
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: document-pipeline / Requirement: Fallos del LLM en el pipeline / Scenario: Clasificador no configurado
    @Test
    void clasificadorNoConfigurado() {
        FakeDocumentExtractor extractor = invoiceExtractor();
        FakeDocumentClassifier classifier = FakeDocumentClassifier.failingWith(new ExtractionFailedException(
                ExtractionFailureReason.NOT_CONFIGURED, "falta ANTHROPIC_API_KEY", null));

        PipelineResult.Failed result = failed(
                PipelineFixtures.pipeline(classifier, extractor).process(PipelineFixtures.invoicePdf(), "f.pdf"));

        assertThat(result.stage()).isEqualTo(PipelineStage.CLASSIFICATION);
        assertThat(result.reason()).isEqualTo(ExtractionFailureReason.NOT_CONFIGURED);
        assertThat(result.message()).isEqualTo("falta ANTHROPIC_API_KEY");
        assertThat(result.usage().calls()).isEmpty();
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: document-pipeline / Requirement: Fallos del LLM en el pipeline / Scenario: Límite de peticiones al clasificar
    @Test
    void limiteDePeticionesAlClasificar() {
        FakeDocumentClassifier classifier =
                FakeDocumentClassifier.failingWith(failure(ExtractionFailureReason.RATE_LIMITED, null));

        PipelineResult.Failed result = failed(PipelineFixtures.pipeline(classifier, invoiceExtractor())
                .process(PipelineFixtures.invoicePdf(), "f.pdf"));

        assertThat(result.stage()).isEqualTo(PipelineStage.CLASSIFICATION);
        assertThat(result.reason()).isEqualTo(ExtractionFailureReason.RATE_LIMITED);
        assertThat(result.reason().retryable()).isTrue();
    }

    private PipelineResult timeoutWhileExtracting() {
        return PipelineFixtures.pipeline(invoiceClassifier.withMetadata(CLASSIFICATION_METADATA),
                        FakeDocumentExtractor.failingWith(failure(ExtractionFailureReason.TIMEOUT, null)))
                .process(PipelineFixtures.invoicePdf(), "f.pdf");
    }

    // Spec: document-pipeline / Requirement: Fallos del LLM en el pipeline / Scenario: Tiempo agotado al extraer
    @Test
    void tiempoAgotadoAlExtraer() {
        PipelineResult.Failed result = failed(timeoutWhileExtracting());

        assertThat(result.stage()).isEqualTo(PipelineStage.EXTRACTION);
        assertThat(result.reason()).isEqualTo(ExtractionFailureReason.TIMEOUT);
        assertThat(result.usage().calls())
                .containsExactly(new LlmCall(PipelineStage.CLASSIFICATION, CLASSIFICATION_METADATA));
        assertThat(result.usage().totalEstimatedCostUsd()).isEqualByComparingTo("0.000125");
    }

    // Spec: document-pipeline / Requirement: Fallos del LLM en el pipeline / Scenario: Salida truncada con metadatos
    @Test
    void salidaTruncadaConMetadatos() {
        ExtractionMetadata truncated = new ExtractionMetadata("anthropic", "claude-opus-5-5", "invoice/v1",
                1200, 16000, 9000, new BigDecimal("0.3248"));

        PipelineResult.Failed result = failed(PipelineFixtures
                .pipeline(invoiceClassifier.withMetadata(CLASSIFICATION_METADATA),
                        FakeDocumentExtractor.failingWith(failure(ExtractionFailureReason.TRUNCATED, truncated)))
                .process(PipelineFixtures.invoicePdf(), "f.pdf"));

        assertThat(result.stage()).isEqualTo(PipelineStage.EXTRACTION);
        assertThat(result.reason()).isEqualTo(ExtractionFailureReason.TRUNCATED);
        assertThat(result.usage().calls()).extracting(LlmCall::stage)
                .containsExactly(PipelineStage.CLASSIFICATION, PipelineStage.EXTRACTION);
        assertThat(result.usage().totalInputTokens()).isEqualTo(2200);
        assertThat(result.usage().totalOutputTokens()).isEqualTo(16050);
        assertThat(result.usage().totalEstimatedCostUsd()).isEqualByComparingTo("0.324925");
    }

    // Spec: document-pipeline / Requirement: Fallos del LLM en el pipeline / Scenario: Excepción inesperada propagada
    @Test
    void excepcionInesperadaPropagada() {
        IllegalStateException unexpected = new IllegalStateException("fallo interno");
        DocumentPipeline pipeline =
                PipelineFixtures.pipeline(FakeDocumentClassifier.throwing(unexpected), invoiceExtractor());

        assertThatThrownBy(() -> pipeline.process(PipelineFixtures.invoicePdf(), "f.pdf")).isSameAs(unexpected);
    }

    private DocumentPipeline summedPipeline() {
        return PipelineFixtures.pipeline(invoiceClassifier.withMetadata(CLASSIFICATION_METADATA),
                invoiceExtractor().withMetadata(EXTRACTION_METADATA));
    }

    // Spec: document-pipeline / Requirement: Metadatos acumulados / Scenario: Clasificación y extracción sumadas
    @Test
    void clasificacionYExtraccionSumadas() {
        PipelineResult.Completed result =
                completed(summedPipeline().process(PipelineFixtures.invoicePdf(), "factura.pdf"));

        assertThat(result.usage().calls()).containsExactly(
                new LlmCall(PipelineStage.CLASSIFICATION, CLASSIFICATION_METADATA),
                new LlmCall(PipelineStage.EXTRACTION, EXTRACTION_METADATA));
        assertThat(result.usage().totalInputTokens()).isEqualTo(2200);
        assertThat(result.usage().totalOutputTokens()).isEqualTo(400);
        assertThat(result.usage().totalLatencyMillis()).isEqualTo(3100);
        assertThat(result.usage().totalEstimatedCostUsd()).isEqualByComparingTo("0.011925");
        assertThat(result.processing().metadata().fileName()).isEqualTo("factura.pdf");
        assertThat(result.processing().metadata().pageCount()).isEqualTo(1);
        assertThat(result.processing().pages().getFirst().source()).isEqualTo(TextSource.NATIVE);
    }

    // Spec: document-pipeline / Requirement: Metadatos acumulados / Scenario: Una llamada sin precio
    @Test
    void unaLlamadaSinPrecio() {
        ExtractionMetadata unpriced = new ExtractionMetadata("anthropic", "claude-haiku-5-5", "classification/v1",
                1000, 50, 800, null);

        PipelineResult.Completed result = completed(PipelineFixtures
                .pipeline(invoiceClassifier.withMetadata(unpriced),
                        invoiceExtractor().withMetadata(EXTRACTION_METADATA))
                .process(PipelineFixtures.invoicePdf(), "factura.pdf"));

        assertThat(result.usage().totalEstimatedCostUsd()).isNull();
        assertThat(result.usage().totalInputTokens()).isEqualTo(2200);
        assertThat(result.usage().totalOutputTokens()).isEqualTo(400);
    }

    // Spec: document-pipeline / Requirement: Metadatos acumulados / Scenario: Llamadas sin metadatos
    @Test
    void llamadasSinMetadatos() {
        PipelineResult.Completed result = completed(PipelineFixtures.pipeline(invoiceClassifier, invoiceExtractor())
                .process(PipelineFixtures.invoicePdf(), "factura.pdf"));

        assertThat(result.usage().calls()).isEmpty();
        assertThat(result.usage().totalEstimatedCostUsd()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // Spec: document-pipeline / Requirement: Registro del pipeline sin datos del documento / Scenario: Log de una factura completada
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logDeUnaFacturaCompletada(CapturedOutput output) {
        summedPipeline().process(PipelineFixtures.invoicePdf(), "factura-cliente-secreto.pdf");

        assertThat(output.getAll()).contains("EXTRACTED", "VALID", "0.011925");
        assertThat(output.getAll()).doesNotContain("F-2026/001", "Suministros Levante SL", "Contiene '",
                "Base imponible", "factura-cliente-secreto");
    }

    // Spec: document-pipeline / Requirement: Registro del pipeline sin datos del documento / Scenario: Log de un rechazo
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logDeUnRechazo(CapturedOutput output) {
        PipelineFixtures.pipeline(invoiceClassifier, invoiceExtractor())
                .process(PipelineFixtures.zipLikeBytes(), "factura-cliente-secreto.pdf");

        assertThat(output.getAll()).contains("NOT_A_PDF").doesNotContain("factura-cliente-secreto");
    }

    // Spec: document-pipeline / Requirement: Registro del pipeline sin datos del documento / Scenario: Log de un fallo
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logDeUnFallo(CapturedOutput output) {
        timeoutWhileExtracting();

        assertThat(output.getAll()).contains("EXTRACTION", "TIMEOUT").doesNotContain("F-2026/001", "\tat ");
    }

    // Spec: document-pipeline / Requirement: Flujo completo de un documento
    @Test
    void elExtractorRecibeElTextoCompletoYNoElExtracto() {
        FakeDocumentExtractor extractor = invoiceExtractor();
        String longPage = String.join("\n", java.util.Collections.nCopies(45, "FACTURA " + "x".repeat(92)));

        PipelineFixtures.pipeline(invoiceClassifier, extractor).process(TestPdfs.nativeText(longPage), "f.pdf");

        assertThat(invoiceClassifier.onlyInvocation().get(1)).hasSize(4000);
        Map<Integer, String> extracted = extractor.invocations().getFirst().pageTexts();
        assertThat(extracted).containsOnlyKeys(1);
        assertThat(extracted.get(1)).hasSizeGreaterThan(4000);
    }

    private static final Optional<LlmModel> UNKNOWN = Optional.empty();

    /** Pasos avisados al procesar el PDF; comprueba además que el resultado es completado, rechazado o fallido. */
    private static List<ProcessingStep> steps(FakeDocumentClassifier classifier, FakeDocumentExtractor extractor,
            byte[] pdf, Class<? extends PipelineResult> expected) {
        List<ProcessingStep> steps = new ArrayList<>();
        PipelineResult result = PipelineFixtures.pipeline(classifier, extractor).process(pdf, "f.pdf", steps::add);
        assertThat(result).isInstanceOf(expected);
        return steps;
    }

    // Spec: processing-progress / Requirement: Avisos de los pasos del procesado / Scenario: Documentos que no pasan por todos los pasos
    @Test
    void documentosQueNoPasanPorTodosLosPasos() {
        FakeDocumentExtractor timeout =
                FakeDocumentExtractor.failingWith(failure(ExtractionFailureReason.TIMEOUT, null));

        assertThat(steps(invoiceClassifier, invoiceExtractor(), PipelineFixtures.zipLikeBytes(),
                PipelineResult.Rejected.class)).containsExactly(new ProcessingStep.PdfReading());
        assertThat(steps(FakeDocumentClassifier.returning(DocumentType.UNSUPPORTED), invoiceExtractor(),
                TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), PipelineResult.Completed.class))
                .containsExactly(new ProcessingStep.PdfReading(), new ProcessingStep.Classification(UNKNOWN));
        assertThat(steps(FakeDocumentClassifier.returning(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE),
                invoiceExtractor(), TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77"), PipelineResult.Completed.class))
                .containsExactly(new ProcessingStep.PdfReading(), new ProcessingStep.Classification(UNKNOWN));
        assertThat(steps(invoiceClassifier, timeout, PipelineFixtures.invoicePdf(), PipelineResult.Failed.class))
                .containsExactly(new ProcessingStep.PdfReading(), new ProcessingStep.Classification(UNKNOWN),
                        new ProcessingStep.Extraction(DocumentType.INVOICE, UNKNOWN));
    }

    // Spec: processing-progress / Requirement: Aviso de cada página con OCR / Scenario: Una página escaneada entre páginas nativas
    @Test
    void avisoDeUnaPaginaEscaneadaEntrePaginasNativas() {
        assertThat(steps(FakeDocumentClassifier.returning(DocumentType.UNSUPPORTED), invoiceExtractor(),
                TestPdfs.threePagesWithScannedSecond(), PipelineResult.Completed.class))
                .containsExactly(new ProcessingStep.PdfReading(), new ProcessingStep.Ocr(2, 3),
                        new ProcessingStep.Classification(UNKNOWN));
    }

    // Spec: processing-progress / Requirement: Aviso de cada página con OCR / Scenario: Páginas en blanco sin LLM
    @Test
    void avisosDePaginasEnBlancoSinLlm() {
        assertThat(steps(invoiceClassifier, invoiceExtractor(), TestPdfs.blank(2), PipelineResult.Completed.class))
                .containsExactly(new ProcessingStep.PdfReading(), new ProcessingStep.Ocr(1, 2),
                        new ProcessingStep.Ocr(2, 2));
        assertThat(invoiceClassifier.invocationCount()).isZero();
    }
}
