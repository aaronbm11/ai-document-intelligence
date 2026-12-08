package com.docintel.document;

import static com.docintel.document.PersistenceFixtures.CREATED_AT;
import static com.docintel.document.PersistenceFixtures.ID_1;
import static com.docintel.document.PersistenceFixtures.ID_2;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.RejectionCode;
import com.docintel.processing.TestPdfs;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * «El servicio de prueba»: {@link DocumentService} sin Spring, con el pipeline de prueba, un repositorio en memoria, un
 * reloj fijo y el generador de ids de la spec. Ningún test llama a un LLM real.
 */
class DocumentServiceTest {

    private final InMemoryDocumentRepository repository = new InMemoryDocumentRepository();
    private final PersistenceFixtures.CountingIds ids = PersistenceFixtures.ids();
    private final FakeDocumentClassifier classifier = PersistenceFixtures.invoiceClassifier();
    private final FakeDocumentExtractor extractor = PersistenceFixtures.invoiceExtractor();

    private DocumentService service(DocumentClassifier classifier, DocumentExtractor extractor) {
        return new DocumentService(PipelineFixtures.pipeline(classifier, extractor), repository,
                PersistenceFixtures.fixedClock(), ids);
    }

    private DocumentService invoiceService() {
        return service(classifier, extractor);
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    // Spec: document-persistence / Requirement: Subida de un documento nuevo / Scenario: Primera subida de la factura
    @Test
    void primeraSubidaDeLaFactura() throws Exception {
        byte[] pdf = PipelineFixtures.invoicePdf();

        SubmissionResult result = invoiceService().submit(pdf, "factura.pdf");

        assertThat(result).isInstanceOf(SubmissionResult.Created.class);
        StoredDocument document = ((SubmissionResult.Created) result).document();
        assertThat(document.id()).isEqualTo(ID_1);
        assertThat(document.createdAt()).isEqualTo(CREATED_AT);
        assertThat(document.sha256()).isEqualTo(sha256(pdf));
        assertThat(document.result().outcome()).isEqualTo(PipelineOutcome.EXTRACTED);
        assertThat(document.result().status()).isEqualTo(DocumentStatus.VALID);
        assertThat(repository.documents()).containsExactly(document);
        assertThat(classifier.invocationCount()).isEqualTo(1);
        assertThat(extractor.invocationCount()).isEqualTo(1);
    }

    // Spec: document-persistence / Requirement: Subida de un documento nuevo / Scenario: Dos documentos distintos
    @Test
    void dosDocumentosDistintos() {
        FakeDocumentClassifier noteClassifier = FakeDocumentClassifier.returning(DocumentType.DELIVERY_NOTE);
        FakeDocumentExtractor noteExtractor = FakeDocumentExtractor.fromFixture(RawFixtures.DELIVERY_NOTE_ALB_0457);
        DocumentClassifier byPdf = pageTexts -> isDeliveryNote(pageTexts.get(1))
                ? noteClassifier.classify(pageTexts) : classifier.classify(pageTexts);
        DocumentExtractor byPdfExtractor = (type, pageTexts) -> isDeliveryNote(pageTexts.get(1))
                ? noteExtractor.extract(type, pageTexts) : extractor.extract(type, pageTexts);
        DocumentService service = service(byPdf, byPdfExtractor);

        SubmissionResult invoice = service.submit(PipelineFixtures.invoicePdf(), "factura.pdf");
        SubmissionResult note = service.submit(PipelineFixtures.deliveryNotePdf(), "albaran.pdf");

        assertThat(invoice).isInstanceOf(SubmissionResult.Created.class);
        assertThat(note).isInstanceOf(SubmissionResult.Created.class);
        assertThat(((SubmissionResult.Created) invoice).document().id()).isEqualTo(ID_1);
        assertThat(((SubmissionResult.Created) note).document().id()).isEqualTo(ID_2);
        assertThat(((SubmissionResult.Created) note).document().result().extraction().orElseThrow().type())
                .isEqualTo(DocumentType.DELIVERY_NOTE);
        assertThat(repository.documents()).hasSize(2);
    }

    private static boolean isDeliveryNote(String text) {
        return text.contains("ALB-0457");
    }

    // Spec: document-persistence / Requirement: Duplicado sin reprocesar / Scenario: Misma factura con otro nombre
    @Test
    void mismaFacturaConOtroNombre() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        DocumentService service = invoiceService();
        service.submit(pdf, "factura.pdf");

        SubmissionResult result = service.submit(pdf.clone(), "copia.pdf");

        assertThat(result).isInstanceOf(SubmissionResult.Duplicate.class);
        StoredDocument document = ((SubmissionResult.Duplicate) result).document();
        assertThat(document.id()).isEqualTo(ID_1);
        assertThat(document.result().processing().metadata().fileName()).isEqualTo("factura.pdf");
        assertThat(classifier.invocationCount()).isEqualTo(1);
        assertThat(extractor.invocationCount()).isEqualTo(1);
        assertThat(ids.calls()).isEqualTo(1);
        assertThat(repository.documents()).hasSize(1);
    }

    // Spec: document-persistence / Requirement: Duplicado sin reprocesar / Scenario: Duplicado sin volver a pasar el OCR
    @Test
    void duplicadoSinVolverAPasarElOcr() {
        FakeOcrEngine ocr = PipelineFixtures.unavailableOcr();
        DocumentPipeline pipeline = new DocumentPipeline(new PdfTextExtractor(ProcessingProperties.defaults(), ocr),
                classifier, extractor, DocumentPipelineProperties.defaults());
        DocumentService service = new DocumentService(pipeline, repository, PersistenceFixtures.fixedClock(), ids);
        byte[] pdf = TestPdfs.builder()
                .nativePage(PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001))
                .scannedPage("TOTAL 181,50")
                .build();
        assertThat(service.submit(pdf, "factura.pdf")).isInstanceOf(SubmissionResult.Created.class);
        assertThat(ocr.requests()).hasSize(1);

        SubmissionResult result = service.submit(pdf, "factura.pdf");

        assertThat(result).isInstanceOf(SubmissionResult.Duplicate.class);
        assertThat(ocr.requests()).hasSize(1);
    }

    // Spec: document-persistence / Requirement: Carrera entre dos subidas / Scenario: Otra subida guarda primero
    @Test
    void otraSubidaGuardaPrimero() throws Exception {
        byte[] pdf = PipelineFixtures.invoicePdf();
        UUID otherId = UUID.fromString("99999999-9999-9999-9999-999999999999");
        StoredDocument other = new StoredDocument(otherId, sha256(pdf), CREATED_AT,
                PersistenceFixtures.completeInvoice(pdf));
        repository.raceWith(other);

        SubmissionResult result = invoiceService().submit(pdf, "factura.pdf");

        assertThat(result).isInstanceOf(SubmissionResult.Duplicate.class);
        assertThat(((SubmissionResult.Duplicate) result).document().id()).isEqualTo(otherId);
        assertThat(repository.documents()).containsExactly(other);
        assertThat(classifier.invocationCount()).isEqualTo(1);
    }

    // Spec: document-persistence / Requirement: Carrera entre dos subidas / Scenario: Duplicado que no aparece
    @Test
    void duplicadoQueNoAparece() {
        repository.alwaysDuplicate();
        DocumentService service = invoiceService();
        byte[] pdf = PipelineFixtures.invoicePdf();

        assertThatThrownBy(() -> service.submit(pdf, "factura.pdf")).isInstanceOf(IllegalStateException.class);
    }

    // Spec: document-persistence / Requirement: Rechazos y fallos sin guardar / Scenario: Fichero que no es PDF
    @Test
    void ficheroQueNoEsPdf() {
        SubmissionResult result = invoiceService().submit(PipelineFixtures.zipLikeBytes(), "factura.pdf");

        assertThat(result).isInstanceOf(SubmissionResult.Rejected.class);
        assertThat(((SubmissionResult.Rejected) result).result().code()).isEqualTo(RejectionCode.NOT_A_PDF);
        assertThat(repository.documents()).isEmpty();
    }

    // Spec: document-persistence / Requirement: Rechazos y fallos sin guardar / Scenario: Fallo del LLM y nuevo intento
    @Test
    void falloDelLlmYNuevoIntento() {
        FakeDocumentClassifier failing = FakeDocumentClassifier.failingWith(new ExtractionFailedException(
                ExtractionFailureReason.NOT_CONFIGURED, "falta la clave", null));
        AtomicReference<FakeDocumentClassifier> current = new AtomicReference<>(failing);
        DocumentService service = service(pageTexts -> current.get().classify(pageTexts), extractor);
        byte[] pdf = PipelineFixtures.invoicePdf();

        SubmissionResult first = service.submit(pdf, "factura.pdf");

        assertThat(first).isInstanceOf(SubmissionResult.Failed.class);
        PipelineResult.Failed failed = ((SubmissionResult.Failed) first).result();
        assertThat(failed.stage()).isEqualTo(PipelineStage.CLASSIFICATION);
        assertThat(failed.reason()).isEqualTo(ExtractionFailureReason.NOT_CONFIGURED);
        assertThat(repository.documents()).isEmpty();

        current.set(classifier);
        SubmissionResult second = service.submit(pdf, "factura.pdf");

        assertThat(second).isInstanceOf(SubmissionResult.Created.class);
        assertThat(failing.invocationCount() + classifier.invocationCount()).isEqualTo(2);
    }

    // Spec: document-persistence / Requirement: Registro del servicio sin datos del documento / Scenario: Log de una subida y su duplicado
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logDeUnaSubidaYSuDuplicado(CapturedOutput output) {
        byte[] pdf = PipelineFixtures.invoicePdf();
        DocumentService service = invoiceService();

        service.submit(pdf, "factura-cliente-secreto.pdf");
        service.submit(pdf, "factura-cliente-secreto.pdf");

        assertThat(output.getAll())
                .contains("Documento guardado: id=11111111-1111-1111-1111-111111111111")
                .contains("Documento duplicado: id=11111111-1111-1111-1111-111111111111")
                .doesNotContain("factura-cliente-secreto", "F-2026/001", "Suministros Levante SL");
    }

    // Spec: document-persistence / Requirement: Subida de un documento nuevo
    @Test
    void consultaPorId() {
        DocumentService service = invoiceService();
        StoredDocument stored = ((SubmissionResult.Created) service.submit(PipelineFixtures.invoicePdf(),
                "factura.pdf")).document();

        assertThat(service.find(ID_1)).contains(stored);
        assertThat(service.find(ID_2)).isEmpty();
    }

    /** Aviso con las invocaciones que llevan el clasificador y el extractor en ese momento. */
    private record Notice(ProcessingStep step, int classifications, int extractions) {}

    // Spec: processing-progress / Requirement: Avisos de los pasos del procesado / Scenario: Pasos de una factura
    @Test
    void pasosDeUnaFactura() {
        List<Notice> notices = new ArrayList<>();

        SubmissionResult result = invoiceService().submit(PipelineFixtures.invoicePdf(), "factura.pdf",
                step -> notices.add(new Notice(step, classifier.invocationCount(), extractor.invocationCount())));

        assertThat(notices).containsExactly(
                new Notice(new ProcessingStep.PdfReading(), 0, 0),
                new Notice(new ProcessingStep.Classification(
                        Optional.of(new LlmModel("anthropic", "claude-haiku-5-5"))), 0, 0),
                new Notice(new ProcessingStep.Extraction(DocumentType.INVOICE,
                        Optional.of(new LlmModel("anthropic", "claude-opus-5-5"))), 1, 0),
                new Notice(new ProcessingStep.Validation(), 1, 1));
        assertThat(result).isInstanceOfSatisfying(SubmissionResult.Created.class, created ->
                assertThat(created.document().result().status()).isEqualTo(DocumentStatus.VALID));
    }

    // Spec: processing-progress / Requirement: Avisos de los pasos del procesado / Scenario: Duplicado sin pasos
    @Test
    void duplicadoSinPasos() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        DocumentService service = invoiceService();
        service.submit(pdf, "factura.pdf");
        List<ProcessingStep> steps = new ArrayList<>();

        SubmissionResult result = service.submit(pdf, "factura.pdf", steps::add);

        assertThat(result).isInstanceOf(SubmissionResult.Duplicate.class);
        assertThat(steps).isEmpty();
    }

    // Spec: processing-progress / Requirement: Fallo de quien escucha / Scenario: Excepción en el primer aviso
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void excepcionEnElPrimerAviso(CapturedOutput output) {
        List<ProcessingStep> steps = new ArrayList<>();

        SubmissionResult result = invoiceService().submit(PipelineFixtures.invoicePdf(), "factura.pdf", step -> {
            steps.add(step);
            throw new IllegalStateException("fallo con F-2026/001");
        });

        assertThat(result).isInstanceOfSatisfying(SubmissionResult.Created.class, created ->
                assertThat(created.document().result().status()).isEqualTo(DocumentStatus.VALID));
        assertThat(steps).hasSize(1);
        assertThat(output.getAll()).containsOnlyOnce("IllegalStateException").doesNotContain("F-2026/001", "\tat ");
        assertThat(output.getAll().lines().filter(line -> line.contains("IllegalStateException")))
                .singleElement().asString().contains("WARN");
    }
}
