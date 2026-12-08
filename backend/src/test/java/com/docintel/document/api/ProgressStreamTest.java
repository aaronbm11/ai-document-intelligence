package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentService;
import com.docintel.document.PipelineFixtures;
import com.docintel.document.api.EventReader.Event;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TestPdfs;
import com.docintel.review.ReviewService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Flujo de eventos de {@code POST /api/documents} en «la API de prueba», con MockMvc. Lo que depende del servidor real
 * está en {@code RealServerProgressTest}. Ningún test llama a un LLM real.
 */
@WebMvcTest(DocumentController.class)
class ProgressStreamTest {

    private static final String DOCUMENTS = "/api/documents";
    private static final String EVENT_STREAM = MediaType.TEXT_EVENT_STREAM_VALUE;
    private static final List<String> INVOICE_STEPS = List.of(
            "{\"step\": \"PDF_READING\"}",
            "{\"step\": \"CLASSIFICATION\", \"provider\": \"anthropic\", \"model\": \"claude-haiku-5-5\"}",
            "{\"step\": \"EXTRACTION\", \"documentType\": \"INVOICE\", \"provider\": \"anthropic\","
                    + " \"model\": \"claude-opus-5-5\"}",
            "{\"step\": \"VALIDATION\"}");

    @TestConfiguration
    static class ApiTestConfiguration {

        @Bean
        PipelineFakes pipelineFakes() {
            return new PipelineFakes();
        }

        @Bean
        DocumentService documentService(PipelineFakes fakes) {
            return fakes.service(ProcessingProperties.defaults());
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

    @BeforeEach
    void resetFakes() {
        fakes.reset();
    }

    /** Envía el PDF; {@code accept} y {@code acceptLanguage} pueden ser nulos. */
    private MvcTestResult send(byte[] content, String fileName, String accept, String acceptLanguage) {
        var request = mvc.post().uri(DOCUMENTS).multipart().file(DocumentControllerTest.file(content, fileName));
        if (accept != null) {
            request.header("Accept", accept);
        }
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return request.exchange();
    }

    private MvcTestResult stream(byte[] content, String acceptLanguage) {
        return send(content, "factura.pdf", EVENT_STREAM, acceptLanguage);
    }

    /** Eventos de un flujo abierto: 200, {@code text/event-stream} y un único evento final detrás de los {@code step}. */
    private static List<Event> events(MvcTestResult result) {
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentType()).isEqualTo("text/event-stream");
        List<Event> events = EventReader.parse(DocumentControllerTest.body(result));
        assertThat(events.getLast().name()).isIn("document", "error");
        assertThat(steps(events)).allMatch(event -> event.name().equals("step"));
        return events;
    }

    private static List<Event> steps(List<Event> events) {
        return events.subList(0, events.size() - 1);
    }

    private static List<String> stepNames(List<Event> events) {
        return steps(events).stream().map(Event::step).toList();
    }

    private static JsonNode last(List<Event> events, String name) {
        assertThat(events.getLast().name()).isEqualTo(name);
        return events.getLast().data();
    }

    private static void assertSteps(List<Event> events, List<String> expected) throws Exception {
        List<Event> steps = steps(events);
        assertThat(steps).hasSameSizeAs(expected);
        for (int i = 0; i < expected.size(); i++) {
            JSONAssert.assertEquals(expected.get(i), steps.get(i).json(), JSONCompareMode.STRICT);
        }
    }

    private static void assertInternalError(JsonNode problem) {
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:internal-error");
        assertThat(problem.get("status").intValue()).isEqualTo(500);
    }

    // Spec: processing-progress / Requirement: Formato del flujo de eventos / Scenario: Flujo de una factura nueva
    @Test
    void flujoDeUnaFacturaNueva() throws Exception {
        MvcTestResult result = stream(PipelineFixtures.invoicePdf(), null);

        List<Event> events = events(result);
        assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("es");
        assertThat(result.getResponse().getHeaders("Vary")).contains("Accept-Language");
        assertThat(result.getResponse().getHeader("Location")).isNull();
        assertThat(events).hasSize(5);
        assertSteps(events, INVOICE_STEPS);
        last(events, "document");
    }

    // Spec: processing-progress / Requirement: Datos de cada paso / Scenario: OCR y modelo desconocido
    @Test
    void ocrYModeloDesconocido() throws Exception {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.UNSUPPORTED));

        List<Event> events = events(stream(TestPdfs.threePagesWithScannedSecond(), null));

        assertSteps(events, List.of("{\"step\": \"PDF_READING\"}",
                "{\"step\": \"OCR\", \"page\": 2, \"pageCount\": 3}",
                "{\"step\": \"CLASSIFICATION\", \"provider\": null, \"model\": null}"));
    }

    // Spec: processing-progress / Requirement: Evento final con el documento / Scenario: Documento nuevo y después duplicado
    @Test
    void documentoNuevoYDespuesDuplicado() throws Exception {
        byte[] pdf = PipelineFixtures.invoicePdf();

        JsonNode created = last(events(stream(pdf, null)), "document");
        List<Event> second = events(stream(pdf, null));
        MvcTestResult fetched = mvc.get().uri(created.get("location").stringValue()).exchange();

        assertThat(created.propertyNames()).containsExactly("created", "location", "document");
        assertThat(created.get("created").booleanValue()).isTrue();
        assertThat(created.get("location").stringValue())
                .isEqualTo("/api/documents/" + created.at("/document/id").stringValue());
        assertThat(created.at("/document/status").stringValue()).isEqualTo("VALID");
        assertThat(second).hasSize(1);
        JsonNode duplicate = last(second, "document");
        assertThat(duplicate.propertyNames()).containsExactly("created", "location", "document");
        assertThat(duplicate.get("created").booleanValue()).isFalse();
        assertThat(duplicate.get("location").isNull()).isTrue();
        assertThat(duplicate.at("/document/id")).isEqualTo(created.at("/document/id"));
        assertThat(fetched.getResponse().getStatus()).isEqualTo(200);
        for (JsonNode event : List.of(created, duplicate)) {
            JSONAssert.assertEquals(DocumentControllerTest.body(fetched), event.get("document").toString(),
                    JSONCompareMode.STRICT);
        }
        assertThat(fakes.classifier().invocationCount()).isEqualTo(1);
        assertThat(fakes.extractor().invocationCount()).isEqualTo(1);
    }

    // Spec: processing-progress / Requirement: Evento final con el documento / Scenario: Documentos sin extracción
    @Test
    void documentosSinExtraccion() {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.UNSUPPORTED));

        List<Event> blank = events(stream(TestPdfs.blank(2), null));
        List<Event> contract = events(stream(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), null));

        for (List<Event> events : List.of(blank, contract)) {
            JsonNode document = last(events, "document");
            assertThat(document.get("created").booleanValue()).isTrue();
            assertThat(document.at("/document/extraction").isNull()).isTrue();
            assertThat(stepNames(events)).doesNotContain("EXTRACTION", "VALIDATION");
        }
        assertThat(last(blank, "document").at("/document/outcome").stringValue()).isEqualTo("NO_TEXT");
        assertThat(last(contract, "document").at("/document/outcome").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(stepNames(blank)).doesNotContain("CLASSIFICATION");
    }

    // Spec: processing-progress / Requirement: Evento final con el documento / Scenario: Documento en inglés
    @Test
    void documentoEnIngles() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw).withMetadata(PipelineFixtures.EXTRACTION_METADATA));

        MvcTestResult english = stream(PipelineFixtures.invoicePdf(), "en");
        fakes.repository().clear();
        MvcTestResult byDefault = stream(PipelineFixtures.invoicePdf(), null);

        assertThat(english.getResponse().getHeader("Content-Language")).isEqualTo("en");
        assertThat(last(events(english), "document").at("/document/validation/findings").valueStream()
                .filter(finding -> finding.get("code").stringValue().equals("TOTAL_INCOHERENTE")))
                .singleElement().satisfies(finding -> assertThat(finding.get("message").stringValue())
                        .isEqualTo("The total (180.00) does not match base + VAT − withholding (181.50)."));
        assertThat(steps(events(english))).hasSize(4).isEqualTo(steps(events(byDefault)));
    }

    // Spec: processing-progress / Requirement: Evento final con el error / Scenario: Fichero que no es PDF
    @Test
    void ficheroQueNoEsPdf() throws Exception {
        List<Event> events = events(stream(PipelineFixtures.zipLikeBytes(), null));
        MvcTestResult json = send(PipelineFixtures.zipLikeBytes(), "factura.pdf", null, null);

        assertThat(stepNames(events)).containsExactly("PDF_READING");
        JsonNode problem = last(events, "error");
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:file-not-a-pdf");
        assertThat(problem.get("status").intValue()).isEqualTo(422);
        assertThat(problem.get("code").stringValue()).isEqualTo("NOT_A_PDF");
        assertThat(problem.get("instance").stringValue()).isEqualTo("/api/documents");
        assertThat(json.getResponse().getStatus()).isEqualTo(422);
        JSONAssert.assertEquals(DocumentControllerTest.body(json), events.getLast().json(), JSONCompareMode.STRICT);
    }

    // Spec: processing-progress / Requirement: Evento final con el error / Scenario: Tiempo agotado al extraer, en inglés
    @Test
    void tiempoAgotadoAlExtraerEnIngles() {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.INVOICE));
        fakes.extractor(FakeDocumentExtractor.failingWith(
                new ExtractionFailedException(ExtractionFailureReason.TIMEOUT, "sin respuesta", null)));

        MvcTestResult result = stream(PipelineFixtures.invoicePdf(), "en");

        List<Event> events = events(result);
        assertThat(stepNames(events)).endsWith("EXTRACTION");
        JsonNode problem = last(events, "error");
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:llm-timeout");
        assertThat(problem.get("status").intValue()).isEqualTo(504);
        assertThat(problem.get("title").stringValue()).isEqualTo("LLM provider timeout");
        assertThat(problem.get("stage").stringValue()).isEqualTo("EXTRACTION");
        assertThat(problem.get("reason").stringValue()).isEqualTo("TIMEOUT");
        assertThat(problem.get("retryable").booleanValue()).isTrue();
        assertThat(result.getResponse().getHeader("Retry-After")).isNull();
        assertThat(fakes.repository().documents()).isEmpty();
    }

    // Spec: processing-progress / Requirement: Evento final con el error / Scenario: Excepción inesperada
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void excepcionInesperada(CapturedOutput output) {
        fakes.classifier(FakeDocumentClassifier.throwing(
                new IllegalStateException("fallo interno con F-2026/001")));

        JsonNode problem = last(events(stream(PipelineFixtures.invoicePdf(), null)), "error");

        assertInternalError(problem);
        assertThat(problem.get("detail").stringValue()).isEqualTo("Error interno al procesar el documento");
        assertThat(problem.propertyNames())
                .containsExactlyInAnyOrder("type", "title", "status", "detail", "instance");
        assertThat(output.getAll())
                .contains("Error interno al procesar la petición: java.lang.IllegalStateException")
                .doesNotContain("F-2026/001", "\tat ");
    }

    // Spec: processing-progress / Requirement: Un único evento final / Scenario: Fallo después de guardar
    @Test
    void falloDespuesDeGuardar() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        fakes.repository().reviews().failNextFind(new IllegalStateException("fallo al leer"));

        MvcTestResult first = stream(pdf, null);
        List<Event> second = events(stream(pdf, null));

        List<Event> events = events(first);
        assertThat(stepNames(events)).containsExactly("PDF_READING", "CLASSIFICATION", "EXTRACTION", "VALIDATION");
        assertInternalError(last(events, "error"));
        assertThat(DocumentControllerTest.body(first)).doesNotContain("event: document");
        assertThat(second).hasSize(1);
        assertThat(last(second, "document").get("created").booleanValue()).isFalse();
        assertThat(fakes.classifier().invocationCount()).isEqualTo(1);
        assertThat(fakes.extractor().invocationCount()).isEqualTo(1);
    }

    // Spec: processing-progress / Requirement: Errores antes de abrir el flujo / Scenario: Petición no válida pidiendo el flujo
    @Test
    void peticionNoValidaPidiendoElFlujo() {
        MvcTestResult withoutFile = mvc.post().uri(DOCUMENTS).multipart()
                .file(new MockMultipartFile("documento", "factura.pdf", "application/pdf",
                        PipelineFixtures.invoicePdf()))
                .header("Accept", EVENT_STREAM).exchange();
        MvcTestResult notMultipart = mvc.post().uri(DOCUMENTS).contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("Accept", EVENT_STREAM).exchange();
        MvcTestResult list = mvc.get().uri(DOCUMENTS).header("Accept", EVENT_STREAM).exchange();

        DocumentControllerTest.assertProblem(withoutFile, 400, "invalid-request");
        DocumentControllerTest.assertProblem(notMultipart, 415, "unsupported-media-type");
        DocumentControllerTest.assertProblem(list, 406, "not-acceptable");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: processing-progress / Requirement: Avisos sin datos del documento / Scenario: Factura con un nombre reconocible
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void facturaConUnNombreReconocible(CapturedOutput output) {
        List<Event> events = events(send(PipelineFixtures.invoicePdf(), "factura-cliente-secreto.pdf", EVENT_STREAM,
                null));

        String[] data = {"factura-cliente-secreto", "F-2026/001", "Suministros Levante SL", "Contiene '"};
        assertThat(steps(events)).hasSize(4).allSatisfy(step -> assertThat(step.json()).doesNotContain(data));
        assertThat(output.getAll()).contains("Documento guardado").doesNotContain(data);
    }

    // Spec: document-api / Requirement: Elección entre JSON y flujo de eventos / Scenario: Peticiones que reciben JSON
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"*/*", "application/json", "application/json, text/plain, */*",
            "application/json, text/event-stream", "text/event-stream;q=0.5, application/json"})
    void peticionesQueRecibenJson(String accept) {
        MvcTestResult result = send(PipelineFixtures.invoicePdf(), "factura.pdf", accept, null);

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getContentType()).isEqualTo("application/json");
        assertThat(result.getResponse().getHeader("Location")).startsWith("/api/documents/");
    }

    // Spec: document-api / Requirement: Elección entre JSON y flujo de eventos / Scenario: Peticiones que reciben el flujo
    @ParameterizedTest
    @ValueSource(strings = {"text/event-stream", "text/event-stream, */*", "text/event-stream, application/json",
            "text/event-stream, application/json;q=0.5"})
    void peticionesQueRecibenElFlujo(String accept) {
        MvcTestResult result = send(PipelineFixtures.invoicePdf(), "factura.pdf", accept, null);

        last(events(result), "document");
        assertThat(result.getResponse().getHeader("Location")).isNull();
    }
}
