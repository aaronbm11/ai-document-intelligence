package com.docintel.evaluation.dataset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.evaluation.Dataset;
import com.docintel.evaluation.DatasetDocument;
import com.docintel.evaluation.DatasetLabel;
import com.docintel.evaluation.DatasetReader;
import com.docintel.evaluation.ExpectedDecision;
import com.docintel.evaluation.ExpectedFinding;
import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.PdfProcessingOutcome;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessedPage;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.ProcessingWarning;
import com.docintel.processing.TextSource;
import com.docintel.processing.WarningCode;
import com.docintel.validation.DeliveryNoteValidator;
import com.docintel.validation.FindingCode;
import com.docintel.validation.InvoiceValidator;
import com.docintel.validation.ValidationDecision;
import com.docintel.validation.ValidationReport;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests sobre el dataset del repositorio ({@code ../evaluation/dataset/v1}, leído desde {@code backend/}). No escriben
 * en el repositorio: las copias y las generaciones van a carpetas temporales.
 */
class DatasetV1Test {

    static final Path DATASET = Path.of("..", "evaluation", "dataset", "v1");
    static final List<String> SCANNED = List.of("inv-10", "inv-11", "dn-06", "uns-03");

    private static Dataset dataset;
    private static Map<String, DatasetGenerator.GeneratedDocument> generated;

    @BeforeAll
    static void load() {
        dataset = DatasetReader.read(DATASET);
        generated = new java.util.LinkedHashMap<>();
        for (DatasetGenerator.GeneratedDocument document : new DatasetGenerator().generate()) {
            generated.put(document.id(), document);
        }
    }

    static PdfTextExtractor extractorWithoutOcr() {
        return new PdfTextExtractor(ProcessingProperties.defaults(), new FakeOcrEngine());
    }

    static ProcessedDocument process(PdfTextExtractor extractor, byte[] pdf) {
        PdfProcessingOutcome outcome = extractor.process(pdf, "dataset.pdf");
        assertThat(outcome).isInstanceOf(PdfProcessingOutcome.Processed.class);
        return ((PdfProcessingOutcome.Processed) outcome).document();
    }

    static byte[] bytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static DatasetLabel label(String id) {
        return dataset.document(id).orElseThrow().label();
    }

    private static Path copyDataset(Path target) throws IOException {
        try (Stream<Path> files = Files.list(DATASET)) {
            for (Path file : files.toList()) {
                Files.copy(file, target.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return target;
    }

    // Spec: evaluation-dataset / Requirement: Ubicación y manifiesto del dataset / Scenario: Manifiesto del dataset v1
    @Test
    void manifiestoDelDatasetV1() {
        assertThat(dataset.manifest().version()).isEqualTo("v1");
        assertThat(dataset.manifest().seed()).isEqualTo(20261209L);
        assertThat(dataset.documents()).hasSize(26);
        assertThat(dataset.documents().getFirst().id()).isEqualTo("inv-01");
        assertThat(dataset.documents().getLast().id()).isEqualTo("uns-03");
        for (var entry : dataset.manifest().documents()) {
            assertThat(DatasetGenerator.sha256(bytes(DATASET.resolve(entry.pdf())))).isEqualTo(entry.sha256());
        }
    }

    // Spec: evaluation-dataset / Requirement: Ubicación y manifiesto del dataset / Scenario: PDF modificado
    @Test
    void pdfModificado(@TempDir Path directory) throws IOException {
        copyDataset(directory);
        Path pdf = directory.resolve("inv-03.pdf");
        byte[] content = Files.readAllBytes(pdf);
        content[content.length - 1] ^= 0x01;
        Files.write(pdf, content);

        assertThatThrownBy(() -> DatasetReader.read(directory))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("inv-03");
    }

    // Spec: evaluation-dataset / Requirement: Ubicación y manifiesto del dataset / Scenario: Etiqueta que falta
    @Test
    void etiquetaQueFalta(@TempDir Path directory) throws IOException {
        copyDataset(directory);
        Files.delete(directory.resolve("dn-02.json"));

        assertThatThrownBy(() -> DatasetReader.read(directory))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("dn-02");
    }

    // Spec: evaluation-dataset / Requirement: Contenido de la etiqueta / Scenario: Etiqueta de factura cargada
    @Test
    void etiquetaDeFacturaCargada() {
        DatasetLabel label = label("inv-01");

        assertThat(label.expectedType()).isEqualTo(DocumentType.INVOICE);
        assertThat(label.expectedDecision()).isEqualTo(ExpectedDecision.VALID);
        assertThat(label.expectedFindings()).isEmpty();
        InvoiceExtraction invoice = (InvoiceExtraction) label.extraction().orElseThrow();
        assertThat(invoice.lines()).hasSize(2);
        assertThat(invoice.taxBreakdown()).hasSize(1);
        assertThat(invoice.taxBreakdown().getFirst().rate().value()).isEqualByComparingTo("21");
        assertThat(invoice.withholding().base().isPresent()).isFalse();
        assertThat(invoice.withholding().rate().isPresent()).isFalse();
        assertThat(invoice.withholding().amount().isPresent()).isFalse();
    }

    // Spec: evaluation-dataset / Requirement: Contenido de la etiqueta / Scenario: Etiqueta de error sembrado
    @Test
    void etiquetaDeErrorSembrado() {
        DatasetLabel label = label("inv-12");

        assertThat(label.expectedDecision()).isEqualTo(ExpectedDecision.NEEDS_REVIEW);
        assertThat(label.expectedFindings())
                .containsExactly(new ExpectedFinding(FindingCode.NIF_INVALIDO, "issuer.taxId"));
    }

    // Spec: evaluation-dataset / Requirement: Valores de la etiqueta / Scenario: Dirección en dos líneas
    @Test
    void direccionEnDosLineas() {
        ExtractedField<String> address =
                ((InvoiceExtraction) label("inv-01").extraction().orElseThrow()).issuer().address();

        assertThat(address.value().split(", ", -1)).hasSize(2);
        assertThat(address.quote()).isEqualTo(address.value().replace(", ", " "));
    }

    private static JsonNode withoutSha256(String manifest) {
        ObjectNode root = (ObjectNode) JsonMapper.builder().build().readTree(manifest);
        root.get("documents").forEach(document -> ((ObjectNode) document).remove("sha256"));
        return root;
    }

    // Spec: evaluation-dataset / Requirement: Generador determinista / Scenario: Dataset del repositorio al día
    @Test
    void datasetDelRepositorioAlDia(@TempDir Path directory) throws IOException {
        new DatasetGenerator().writeTo(directory);

        assertThat(withoutSha256(Files.readString(directory.resolve("manifest.json"))))
                .isEqualTo(withoutSha256(Files.readString(DATASET.resolve("manifest.json"))));
        PdfTextExtractor extractor = extractorWithoutOcr();
        for (DatasetDocument document : dataset.documents()) {
            String id = document.id();
            assertThat(Files.readString(directory.resolve(id + ".json")))
                    .as(id).isEqualTo(Files.readString(DATASET.resolve(id + ".json")));
            if (!document.label().scanned()) {
                assertThat(process(extractor, Files.readAllBytes(directory.resolve(id + ".pdf"))).pageTexts())
                        .as(id).isEqualTo(process(extractor, bytes(document.pdf())).pageTexts());
            }
        }
    }

    // Spec: evaluation-dataset / Requirement: Composición del dataset v1 / Scenario: Recuentos del dataset
    @Test
    void recuentosDelDataset() {
        List<DatasetLabel> labels = dataset.documents().stream().map(DatasetDocument::label).toList();
        assertThat(labels.stream().filter(l -> l.expectedType() == DocumentType.INVOICE)).hasSize(15);
        assertThat(labels.stream().filter(l -> l.expectedType() == DocumentType.DELIVERY_NOTE)).hasSize(8);
        assertThat(labels.stream().filter(l -> l.expectedType() == DocumentType.UNSUPPORTED)).hasSize(3);
        for (String layout : List.of("A", "B", "C")) {
            assertThat(labels.stream().filter(l -> l.layout().equals(layout)).count()).isGreaterThanOrEqualTo(7);
        }
        assertThat(labels.stream().filter(DatasetLabel::scanned).map(DatasetLabel::id)).containsExactlyElementsOf(
                SCANNED);
        assertThat(labels.stream().filter(l -> l.pageCount() > 1)
                .map(l -> l.id() + ":" + l.pageCount()))
                .containsExactly("inv-06:2", "inv-07:3", "dn-04:2", "uns-02:2");
        assertThat(dataset.documents().stream().filter(DatasetDocument::pilot).map(DatasetDocument::id))
                .containsExactly("inv-02", "dn-01");
    }

    // Spec: evaluation-dataset / Requirement: Composición del dataset v1 / Scenario: Variedad de facturas y albaranes
    @Test
    void variedadDeFacturasYAlbaranes() {
        List<InvoiceExtraction> invoices = new ArrayList<>();
        List<DeliveryNoteExtraction> notes = new ArrayList<>();
        for (DatasetDocument document : dataset.documents()) {
            switch (document.label().extraction().orElse(null)) {
                case InvoiceExtraction invoice -> invoices.add(invoice);
                case DeliveryNoteExtraction note -> notes.add(note);
                case null -> { }
            }
        }
        assertThat(invoices.stream().filter(i -> i.taxBreakdown().size() == 1).count()).isGreaterThanOrEqualTo(3);
        assertThat(invoices.stream().filter(i -> i.taxBreakdown().size() >= 2).count()).isGreaterThanOrEqualTo(3);
        assertThat(invoices.stream().filter(i -> i.taxBreakdown().size() == 3).count()).isGreaterThanOrEqualTo(1);
        assertThat(invoices.stream().filter(i -> i.withholding().amount().isPresent()).count())
                .isGreaterThanOrEqualTo(2);
        assertThat(notes.stream().filter(DeliveryNoteExtraction::isValued).count()).isGreaterThanOrEqualTo(2);
        assertThat(notes.stream().filter(n -> !n.isValued()).count()).isGreaterThanOrEqualTo(2);
        assertThat(notes.stream().filter(n -> Boolean.TRUE.equals(n.receiptSignaturePresent().value())).count())
                .isGreaterThanOrEqualTo(2);
        assertThat(notes.stream().filter(n -> !n.receiptSignaturePresent().isPresent()).count())
                .isGreaterThanOrEqualTo(2);
    }

    // Spec: evaluation-dataset / Requirement: Composición del dataset v1 / Scenario: Errores sembrados
    @Test
    void erroresSembrados() {
        assertThat(dataset.documents().stream()
                .filter(d -> d.label().expectedDecision() == ExpectedDecision.NEEDS_REVIEW)
                .map(d -> d.id() + " " + d.label().expectedFindings()))
                .containsExactly(
                        "inv-12 " + List.of(new ExpectedFinding(FindingCode.NIF_INVALIDO, "issuer.taxId")),
                        "inv-13 " + List.of(new ExpectedFinding(FindingCode.TOTAL_INCOHERENTE, "total")),
                        "inv-14 " + List.of(new ExpectedFinding(FindingCode.VENCIMIENTO_ANTERIOR_A_EMISION,
                                "dueDate")),
                        "inv-15 " + List.of(new ExpectedFinding(FindingCode.SUMA_LINEAS_INCOHERENTE, "taxableBase")),
                        "dn-07 " + List.of(new ExpectedFinding(FindingCode.CANTIDAD_NO_POSITIVA,
                                "lines[1].quantity")),
                        "dn-08 " + List.of(new ExpectedFinding(FindingCode.SUMA_LINEAS_INCOHERENTE, "total")));
    }

    // Spec: evaluation-dataset / Requirement: Solo datos inventados / Scenario: Partes del catálogo inventado
    @Test
    void partesDelCatalogoInventado() {
        List<String> addresses = DatasetCatalog.ADDRESSES.stream().map(DatasetCatalog.Address::value).toList();
        int checked = 0;
        for (DatasetDocument document : dataset.documents()) {
            List<ExtractedField<String>> names = new ArrayList<>();
            List<ExtractedField<String>> partyAddresses = new ArrayList<>();
            switch (document.label().extraction().orElse(null)) {
                case InvoiceExtraction invoice -> {
                    names.add(invoice.issuer().name());
                    names.add(invoice.recipient().name());
                    partyAddresses.add(invoice.issuer().address());
                    partyAddresses.add(invoice.recipient().address());
                }
                case DeliveryNoteExtraction note -> {
                    names.add(note.supplier().name());
                    names.add(note.customer().name());
                }
                case null -> { }
            }
            for (ExtractedField<String> name : names) {
                if (name.isPresent()) {
                    assertThat(DatasetCatalog.COMPANIES).as(document.id()).contains(name.value());
                    checked++;
                }
            }
            for (ExtractedField<String> address : partyAddresses) {
                if (address.isPresent()) {
                    assertThat(addresses).as(document.id()).contains(address.value());
                    checked++;
                }
            }
        }
        assertThat(checked).isEqualTo(15 * 4 + 8 * 2);
    }

    /** Texto por página que corresponde a la etiqueta: el del PDF o, en los escaneados, el dibujado antes. */
    private static Map<Integer, String> referenceText(DatasetDocument document) {
        byte[] pdf = document.label().scanned()
                ? generated.get(document.id()).nativePdf()
                : bytes(document.pdf());
        return process(extractorWithoutOcr(), pdf).pageTexts();
    }

    private static ValidationReport validate(DatasetDocument document) {
        ExtractionResult extraction = document.label().extraction().orElseThrow();
        Map<Integer, String> texts = referenceText(document);
        return switch (extraction) {
            case InvoiceExtraction invoice -> new InvoiceValidator().validate(invoice, texts);
            case DeliveryNoteExtraction note -> new DeliveryNoteValidator().validate(note, texts);
        };
    }

    private static List<ExpectedFinding> findings(ValidationReport report) {
        return report.findings().stream().map(f -> new ExpectedFinding(f.code(), f.path())).toList();
    }

    // Spec: evaluation-dataset / Requirement: Verdad de referencia coherente / Scenario: Factura válida coherente
    @Test
    void facturaValidaCoherente() {
        ValidationReport report = validate(dataset.document("inv-01").orElseThrow());
        assertThat(report.decision()).isEqualTo(ValidationDecision.VALID);
        assertThat(report.findings()).isEmpty();
    }

    // Spec: evaluation-dataset / Requirement: Verdad de referencia coherente / Scenario: Error sembrado detectado
    @Test
    void errorSembradoDetectado() {
        ValidationReport report = validate(dataset.document("inv-15").orElseThrow());
        assertThat(report.decision()).isEqualTo(ValidationDecision.NEEDS_REVIEW);
        assertThat(findings(report))
                .containsExactly(new ExpectedFinding(FindingCode.SUMA_LINEAS_INCOHERENTE, "taxableBase"));
    }

    // Spec: evaluation-dataset / Requirement: Verdad de referencia coherente / Scenario: Todos los documentos coherentes
    @Test
    void todosLosDocumentosCoherentes() {
        int validated = 0;
        for (DatasetDocument document : dataset.documents()) {
            if (document.label().expectedType() == DocumentType.UNSUPPORTED) {
                continue;
            }
            ValidationReport report = validate(document);
            assertThat(report.decision().name()).as(document.id())
                    .isEqualTo(document.label().expectedDecision().name());
            assertThat(findings(report)).as(document.id())
                    .containsExactlyElementsOf(document.label().expectedFindings());
            assertThat(report.findings()).as(document.id()).noneMatch(f -> f.code() == FindingCode.SIN_RESPALDO);
            validated++;
        }
        assertThat(validated).isEqualTo(23);
    }

    // Spec: evaluation-dataset / Requirement: Texto de los PDF del dataset / Scenario: Nativos y escaneados sin OCR
    @Test
    void nativosYEscaneadosSinOcr() {
        PdfTextExtractor extractor = extractorWithoutOcr();
        int natives = 0;
        for (DatasetDocument document : dataset.documents()) {
            ProcessedDocument processed = process(extractor, bytes(document.pdf()));
            if (SCANNED.contains(document.id())) {
                for (ProcessedPage page : processed.pages()) {
                    assertThat(processed.warnings()).as(document.id())
                            .anyMatch(w -> w.code() == WarningCode.OCR_UNAVAILABLE && w.page() == page.number());
                }
            } else {
                assertThat(processed.pages()).as(document.id()).allMatch(page -> page.source() == TextSource.NATIVE);
                assertThat(processed.warnings()).as(document.id()).extracting(ProcessingWarning::code).isEmpty();
                natives++;
            }
        }
        assertThat(natives).isEqualTo(22);
    }
}
