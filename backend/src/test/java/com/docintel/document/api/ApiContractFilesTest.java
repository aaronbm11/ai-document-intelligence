package com.docintel.document.api;

import static com.docintel.document.PipelineFixtures.CLASSIFICATION_METADATA;
import static com.docintel.document.PipelineFixtures.EXTRACTION_METADATA;
import static com.docintel.document.api.DocumentControllerTest.MAPPER;
import static com.docintel.document.api.DocumentControllerTest.body;
import static com.docintel.document.api.DocumentControllerTest.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentService;
import com.docintel.document.DocumentStatus;
import com.docintel.document.PipelineFixtures;
import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineStage;
import com.docintel.document.ProcessingStep;
import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.FormatIssue;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.RejectionCode;
import com.docintel.processing.TestPdfs;
import com.docintel.processing.TextSource;
import com.docintel.processing.WarningCode;
import com.docintel.review.ChangeOperation;
import com.docintel.review.ReviewActionType;
import com.docintel.review.ReviewErrorCode;
import com.docintel.review.ReviewService;
import com.docintel.review.ReviewStatus;
import com.docintel.validation.FindingCode;
import com.docintel.validation.Severity;
import com.docintel.validation.ValidationDecision;
import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.node.ObjectNode;

/**
 * «Los ficheros del contrato»: respuestas reales de «la API de prueba», guardadas en {@code frontend/contract/} para
 * que el frontend compruebe con ellas sus esquemas. Si la API cambia, este test falla hasta regenerarlos con
 * {@code ./mvnw test -Dtest=ApiContractFilesTest -Dcontract.update=true}. Ningún test llama a un LLM real.
 *
 * <p>Los ids y las fechas salen de un generador y un reloj fijos; los tamaños y las duraciones, que cambian en cada
 * ejecución, se sustituyen por valores fijos.
 */
@WebMvcTest({DocumentController.class, ReviewController.class})
class ApiContractFilesTest {

    private static final Path DIRECTORY = Path.of("../frontend/contract");
    private static final boolean UPDATE = Boolean.getBoolean("contract.update");

    private static final String DOCUMENTS = "/api/documents";
    private static final String ID_PREFIX = "3f2b8c1e-0000-4000-8000-00000000000";
    /** Ids de los documentos, también en {@code list.json}: cada fichero de un documento tiene el suyo. */
    private static final int VALID = 1;
    private static final int DOUBTFUL = 2;
    private static final int ISSUES = 3;
    private static final int REVIEWED = 4;
    private static final int DELIVERY_NOTE = 5;
    private static final int UNSUPPORTED = 6;
    private static final int AMBIGUOUS = 7;
    private static final int NO_TEXT = 8;
    private static final int SCANNED = 9;

    private static final ExtractionMetadata DELIVERY_NOTE_METADATA = new ExtractionMetadata("anthropic",
            "claude-opus-5-5", "delivery-note/v1", 1100, 320, 2100, new BigDecimal("0.0108"));

    /** Id del siguiente documento; su fecha es un día de diciembre de 2026, así que el orden de la lista es fijo. */
    private static final class NextDocument {

        private int number;

        private UUID id() {
            return UUID.fromString(ID_PREFIX + number);
        }

        private Instant createdAt() {
            return Instant.parse("2026-12-0" + number + "T10:00:00.123456Z");
        }
    }

    @TestConfiguration
    static class ApiTestConfiguration {

        @Bean
        PipelineFakes pipelineFakes() {
            return new PipelineFakes();
        }

        @Bean
        NextDocument nextDocument() {
            return new NextDocument();
        }

        @Bean
        DocumentService documentService(PipelineFakes fakes, NextDocument next) {
            InstantSource clock = next::createdAt;
            return new DocumentService(fakes.pipeline(ProcessingProperties.defaults()), fakes.repository(),
                    clock.withZone(ZoneOffset.UTC), next::id);
        }

        @Bean
        ReviewService reviewService(PipelineFakes fakes) {
            return fakes.reviewService();
        }
    }

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private PipelineFakes fakes;

    @Autowired
    private NextDocument next;

    /** Nombre de cada fichero y cómo se genera. */
    private Map<String, Supplier<String>> files() {
        Map<String, Supplier<String>> files = new LinkedHashMap<>();
        files.put("invoice-valid.json", () -> document(uploadInvoice(VALID)));
        files.put("invoice-doubtful.json", () -> document(uploadDoubtful(DOUBTFUL)));
        files.put("invoice-issues.json", () -> document(uploadIssues()));
        files.put("invoice-reviewed.json", () -> document(uploadReviewed()));
        files.put("delivery-note.json", () -> document(uploadDeliveryNote()));
        files.put("unsupported.json", () -> document(uploadUnsupported()));
        files.put("ambiguous.json", () -> document(uploadAmbiguous()));
        files.put("no-text.json", () -> document(uploadBlank()));
        files.put("list.json", this::list);
        files.put("problem-llm-timeout.json", this::llmTimeout);
        files.put("problem-llm-not-configured.json", this::llmNotConfigured);
        files.put("problem-file-too-large.json", this::fileTooLarge);
        files.put("problem-invalid-review.json", this::invalidReview);
        files.put("problem-version-conflict.json", this::versionConflict);
        files.put("problem-review-closed.json", this::reviewClosed);
        files.put("problem-document-not-found.json", () -> body(404, get("/" + ID_PREFIX + 0)));
        files.put("stream-invoice.txt", () -> stream(VALID, invoicePdf(VALID), "factura.pdf"));
        files.put("stream-duplicate.txt", this::duplicateStream);
        files.put("stream-ocr-unsupported.txt", this::ocrUnsupportedStream);
        files.put("stream-timeout.txt", this::timeoutStream);
        files.put("catalog.json", ApiContractFilesTest::catalog);
        return files;
    }

    // Spec: web-app / Requirement: Contrato con la API / Scenario: Ficheros al día con el backend
    @TestFactory
    Stream<DynamicTest> ficherosAlDiaConElBackend() {
        return files().entrySet().stream().map(entry -> DynamicTest.dynamicTest(entry.getKey(), () -> {
            fakes.reset();
            String generated = fixed(entry.getValue().get());
            Path file = DIRECTORY.resolve(entry.getKey());
            boolean isJson = entry.getKey().endsWith(".json");
            if (UPDATE) {
                Files.createDirectories(DIRECTORY);
                Files.writeString(file, isJson ? pretty(generated) : generated, StandardCharsets.UTF_8);
            }
            assertThat(file).as("regenera el contrato con -Dcontract.update=true").exists();
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            if (isJson) {
                JSONAssert.assertEquals(saved, generated, JSONCompareMode.STRICT);
            } else {
                assertThat(generated).isEqualTo(saved);
            }
        }));
    }

    // Spec: web-app / Requirement: Contrato con la API / Scenario: Ficheros al día con el backend
    @Test
    void ningunFicheroSinGenerar() throws IOException {
        try (Stream<Path> saved = Files.list(DIRECTORY)) {
            assertThat(saved.map(file -> file.getFileName().toString())).isSubsetOf(files().keySet());
        }
    }

    // --- Documentos ---

    private String uploadInvoice(int number) {
        return upload(number, invoicePdf(number), "factura.pdf");
    }

    /** «La factura dudosa»: el total no cuadra con la base y el IVA. */
    private String uploadDoubtful(int number) {
        fakes.extractor(new FakeDocumentExtractor(doubtful()).withMetadata(EXTRACTION_METADATA));
        return upload(number, invoicePdf(number), "factura-dudosa.pdf");
    }

    private static ObjectNode doubtful() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        return RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
    }

    private String uploadIssues() {
        ObjectNode raw = doubtful();
        RawFixtures.set(raw, "issueDate", "31/02/2026", 1, "Fecha: 27/11/2026");
        RawFixtures.set(raw, "number", "F-2026/001", 1, "FACTURA Nº F-2026/999");
        fakes.extractor(new FakeDocumentExtractor(raw).withMetadata(EXTRACTION_METADATA));
        return upload(ISSUES, invoicePdf(ISSUES), "factura-con-incidencias.pdf");
    }

    private String uploadReviewed() {
        String id = uploadDoubtful(REVIEWED);
        body(200, review(id, "corrections", correction(0, set("total", "181.50"),
                "{\"op\": \"REMOVE\", \"path\": \"lines[0]\"}", "{\"op\": \"ADD\", \"path\": \"lines\"}")));
        body(200, approve(id, 1));
        return id;
    }

    private String uploadDeliveryNote() {
        fakes.classifier(FakeDocumentClassifier.returning(List.of(DocumentType.DELIVERY_NOTE),
                "Contiene 'ALBARÁN Nº ALB-0457'").withMetadata(CLASSIFICATION_METADATA));
        fakes.extractor(FakeDocumentExtractor.fromFixture(RawFixtures.DELIVERY_NOTE_ALB_0457)
                .withMetadata(DELIVERY_NOTE_METADATA));
        return upload(DELIVERY_NOTE, PipelineFixtures.deliveryNotePdf(), "albaran.pdf");
    }

    private String uploadUnsupported() {
        fakes.classifier(FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED),
                "Contrato de arrendamiento, no es factura ni albarán").withMetadata(CLASSIFICATION_METADATA));
        return upload(UNSUPPORTED, TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), "contrato.pdf");
    }

    private String uploadAmbiguous() {
        fakes.classifier(FakeDocumentClassifier.returning(
                List.of(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE), "Se titula 'ALBARÁN-FACTURA Nº 77'")
                .withMetadata(CLASSIFICATION_METADATA));
        return upload(AMBIGUOUS, TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77"), "dudoso.pdf");
    }

    private String uploadBlank() {
        return upload(NO_TEXT, TestPdfs.blank(2), "blanco.pdf");
    }

    /** Un documento en cada estado de revisión. */
    private String list() {
        uploadInvoice(VALID);
        uploadDoubtful(DOUBTFUL);
        uploadReviewed();
        String blank = uploadBlank();
        body(200, review(blank, "rejection",
                "{\"version\": 0, \"reviewer\": \"Ana López\", \"reason\": \"Página en blanco\"}"));
        return body(200, get(""));
    }

    // --- Errores ---

    private void extractionTimeout() {
        fakes.extractor(FakeDocumentExtractor.failingWith(
                new ExtractionFailedException(ExtractionFailureReason.TIMEOUT, "tiempo agotado", null)));
    }

    private String llmTimeout() {
        extractionTimeout();
        return body(504, send(VALID, invoicePdf(VALID), "factura.pdf", null));
    }

    private String llmNotConfigured() {
        fakes.classifier(FakeDocumentClassifier.failingWith(
                new ExtractionFailedException(ExtractionFailureReason.NOT_CONFIGURED, "sin clave", null)));
        return body(503, send(VALID, invoicePdf(VALID), "factura.pdf", null));
    }

    private String fileTooLarge() {
        int size = (int) ProcessingProperties.defaults().maxFileSizeBytes() + 1;
        byte[] content = Arrays.copyOf("%PDF-".getBytes(StandardCharsets.US_ASCII), size);
        return body(413, send(VALID, content, "grande.pdf", null));
    }

    private String invalidReview() {
        return body(422, review(uploadInvoice(VALID), "corrections",
                correction(0, set("total", "190.00"), set("currency", "EUX"))));
    }

    private String versionConflict() {
        String id = uploadDoubtful(DOUBTFUL);
        body(200, review(id, "corrections", correction(0, set("currency", "EUR"))));
        return body(409, review(id, "corrections", correction(0, set("total", "181.50"))));
    }

    private String reviewClosed() {
        String id = uploadDoubtful(DOUBTFUL);
        body(200, approve(id, 0));
        return body(409, review(id, "corrections", correction(0, set("total", "181.50"))));
    }

    // --- Flujos ---

    private String stream(int number, byte[] pdf, String fileName) {
        return body(200, send(number, pdf, fileName, MediaType.TEXT_EVENT_STREAM_VALUE));
    }

    private String duplicateStream() {
        byte[] pdf = invoicePdf(VALID);
        upload(VALID, pdf, "factura.pdf");
        return stream(VALID, pdf, "factura.pdf");
    }

    /** Página 2 escaneada, modelo desconocido y documento no soportado. */
    private String ocrUnsupportedStream() {
        fakes.ocr(new FakeOcrEngine().text(2, "Cláusula segunda: duración del contrato"));
        fakes.classifier(FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED),
                "Contrato de arrendamiento, no es factura ni albarán"));
        return stream(SCANNED, TestPdfs.threePagesWithScannedSecond(), "contrato.pdf");
    }

    private String timeoutStream() {
        extractionTimeout();
        return stream(VALID, invoicePdf(VALID), "factura.pdf");
    }

    // --- Catálogo ---

    private static String catalog() {
        Map<String, Object> catalog = new LinkedHashMap<>();
        Map<String, List<String>> enums = new LinkedHashMap<>();
        for (Class<? extends Enum<?>> type : List.of(DocumentStatus.class, PipelineOutcome.class, DocumentType.class,
                PipelineStage.class, TextSource.class, WarningCode.class, RejectionCode.class,
                ExtractionFailureReason.class, ValidationDecision.class, Severity.class, FindingCode.class,
                ReviewStatus.class, ReviewActionType.class, ChangeOperation.class, ReviewErrorCode.class)) {
            enums.put(type.getSimpleName(), Arrays.stream(type.getEnumConstants()).map(Enum::name).toList());
        }
        // No es un enum, sino una interfaz sellada: PdfReading es el paso PDF_READING.
        enums.put("ProcessingStep", Arrays.stream(ProcessingStep.class.getPermittedSubclasses())
                .map(step -> step.getSimpleName().replaceAll("(?<=[a-z])(?=[A-Z])", "_").toUpperCase(Locale.ROOT))
                .toList());
        catalog.put("enums", enums);
        Map<String, Map<String, String>> fields = new LinkedHashMap<>();
        fields.put(DocumentType.INVOICE.name(), fields(InvoiceExtraction.class, "", new LinkedHashMap<>()));
        fields.put(DocumentType.DELIVERY_NOTE.name(),
                fields(DeliveryNoteExtraction.class, "", new LinkedHashMap<>()));
        catalog.put("fields", fields);
        catalog.put("maxFileSizeBytes", ProcessingProperties.defaults().maxFileSizeBytes());
        catalog.put("maxPages", ProcessingProperties.defaults().maxPages());
        return MAPPER.writeValueAsString(catalog);
    }

    /** Ruta de cada campo hoja, con {@code []} en las listas, y su tipo Java. */
    private static Map<String, String> fields(Class<?> type, String prefix, Map<String, String> fields) {
        for (RecordComponent component : type.getRecordComponents()) {
            String path = prefix + component.getName();
            if (component.getType() == ExtractedField.class) {
                fields.put(path, argument(component).getSimpleName());
            } else if (component.getType() == List.class) {
                if (argument(component) != FormatIssue.class) {
                    fields(argument(component), path + "[].", fields);
                }
            } else if (component.getType().isRecord()) {
                fields(component.getType(), path + ".", fields);
            }
        }
        return fields;
    }

    private static Class<?> argument(RecordComponent component) {
        return (Class<?>) ((ParameterizedType) component.getGenericType()).getActualTypeArguments()[0];
    }

    // --- Peticiones ---

    /** «El PDF de la factura» con un comentario final, para que el de cada documento tenga otro SHA-256. */
    private static byte[] invoicePdf(int number) {
        byte[] pdf = PipelineFixtures.invoicePdf();
        byte[] comment = ("\n% " + number + "\n").getBytes(StandardCharsets.US_ASCII);
        byte[] result = Arrays.copyOf(pdf, pdf.length + comment.length);
        System.arraycopy(comment, 0, result, pdf.length, comment.length);
        return result;
    }

    private MvcTestResult send(int number, byte[] pdf, String fileName, String accept) {
        next.number = number;
        var request = mvc.post().uri(DOCUMENTS).multipart().file(DocumentControllerTest.file(pdf, fileName));
        if (accept != null) {
            request.header("Accept", accept);
        }
        return request.exchange();
    }

    private String upload(int number, byte[] pdf, String fileName) {
        MvcTestResult result = send(number, pdf, fileName, null);
        body(201, result);
        return json(result).get("id").stringValue();
    }

    private MvcTestResult get(String path) {
        return mvc.get().uri(DOCUMENTS + path).exchange();
    }

    private String document(String id) {
        return body(200, get("/" + id));
    }

    private MvcTestResult review(String id, String action, String json) {
        return mvc.post().uri(DOCUMENTS + "/" + id + "/review/" + action).contentType(MediaType.APPLICATION_JSON)
                .content(json).exchange();
    }

    private MvcTestResult approve(String id, int version) {
        return review(id, "approval", "{\"version\": " + version
                + ", \"reviewer\": \"Ana López\", \"reason\": \"El papel está mal sumado\"}");
    }

    private static String correction(int version, String... changes) {
        return "{\"version\": " + version + ", \"reviewer\": \"Ana López\", \"changes\": ["
                + String.join(", ", changes) + "]}";
    }

    private static String set(String path, String value) {
        return "{\"op\": \"SET\", \"path\": \"" + path + "\", \"value\": \"" + value + "\"}";
    }

    private static String body(int status, MvcTestResult result) {
        assertThat(result.getResponse().getStatus()).as(DocumentControllerTest.body(result)).isEqualTo(status);
        return DocumentControllerTest.body(result);
    }

    /** Tamaño y duración fijos, en un JSON o en un flujo. */
    private static String fixed(String response) {
        return response.replaceAll("\"sizeBytes\":\\d+", "\"sizeBytes\":18432")
                .replaceAll("\"durationMillis\":\\d+", "\"durationMillis\":120");
    }

    private static String pretty(String json) {
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(MAPPER.readTree(json)) + "\n";
    }
}
