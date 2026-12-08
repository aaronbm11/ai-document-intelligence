package com.docintel.document.api;

import static com.docintel.document.api.DocumentControllerTest.MAPPER;
import static com.docintel.document.api.DocumentControllerTest.body;
import static com.docintel.document.api.DocumentControllerTest.json;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentService;
import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TestPdfs;
import com.docintel.review.ReviewService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * «La API de prueba» con la revisión: los dos controladores y su advice con MockMvc, el pipeline con los fakes y la
 * revisión en memoria sobre los mismos documentos. También la lista y la descarga del PDF. Ningún test llama a un LLM.
 */
@WebMvcTest({DocumentController.class, ReviewController.class})
class ReviewControllerTest {

    private static final String DOCUMENTS = "/api/documents";
    private static final String UNKNOWN_ID = "3f2b8c1e-0000-4000-8000-000000000000";
    private static final String ABSENT = "{\"value\": null, \"page\": null, \"quote\": null}";
    private static final String SET_TOTAL = "{\"op\": \"SET\", \"path\": \"total\", \"value\": \"181.50\"}";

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

    // --- Peticiones ---

    private MvcTestResult send(byte[] pdf, String fileName) {
        return mvc.post().uri(DOCUMENTS).multipart().file(DocumentControllerTest.file(pdf, fileName)).exchange();
    }

    private String upload(byte[] pdf, String fileName) {
        MvcTestResult result = send(pdf, fileName);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json(result).get("id").stringValue();
    }

    private String uploadInvoice() {
        return upload(PipelineFixtures.invoicePdf(), "factura.pdf");
    }

    private String uploadBlank() {
        return upload(TestPdfs.blank(2), "blanco.pdf");
    }

    private String uploadContract() {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.UNSUPPORTED)
                .withMetadata(PipelineFixtures.CLASSIFICATION_METADATA));
        return upload(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), "contrato.pdf");
    }

    private MvcTestResult get(String path) {
        return mvc.get().uri(path).exchange();
    }

    /** {@code POST} de un JSON a una acción de revisión ({@code corrections}, {@code approval} o {@code rejection}). */
    private MvcTestResult review(String id, String action, String body) {
        return mvc.post().uri(DOCUMENTS + "/" + id + "/review/" + action).contentType(MediaType.APPLICATION_JSON)
                .content(body).exchange();
    }

    private static String correction(int version, String... changes) {
        return "{\"version\": " + version + ", \"reviewer\": \"Ana López\", \"changes\": ["
                + String.join(", ", changes) + "]}";
    }

    private static String setCurrency() {
        return "{\"op\": \"SET\", \"path\": \"currency\", \"value\": \"EUR\"}";
    }

    private static JsonNode assertOk(MvcTestResult result) {
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(200);
        return json(result);
    }

    /** Problem Details en español, con los textos de la tabla de su {@code type}. */
    private static JsonNode assertProblem(MvcTestResult result, int status, String slug) {
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(status);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        JsonNode problem = json(result);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:" + slug);
        assertThat(problem.get("title").stringValue()).isEqualTo(ProblemTexts.of(slug).title());
        assertThat(problem.get("detail").stringValue()).isEqualTo(ProblemTexts.of(slug).detail());
        return problem;
    }

    private int currentVersion(String id) {
        return assertOk(get(DOCUMENTS + "/" + id)).at("/review/version").intValue();
    }

    // --- Rutas de revisión ---

    // Spec: document-api / Requirement: Rutas de revisión / Scenario: Corregir el total
    @Test
    void corregirElTotal() throws Exception {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));
        String id = uploadInvoice();

        MvcTestResult result = review(id, "corrections", correction(0, SET_TOTAL));

        JsonNode body = assertOk(result);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(body.get("status").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(body.at("/extraction/fields/total"))
                .isEqualTo(MAPPER.readTree("{\"value\": \"180.00\", \"page\": 1, \"quote\": \"TOTAL 181,50\"}"));
        assertThat(body.at("/review/status").stringValue()).isEqualTo("PENDING");
        assertThat(body.at("/review/version").intValue()).isEqualTo(1);
        assertThat(body.at("/review/correctedPaths")).isEqualTo(MAPPER.readTree("[\"total\"]"));
        assertThat(body.at("/review/extraction/fields/total"))
                .isEqualTo(MAPPER.readTree("{\"value\": \"181.50\", \"page\": null, \"quote\": null}"));
        assertThat(body.at("/review/validation"))
                .isEqualTo(MAPPER.readTree("{\"decision\": \"VALID\", \"findings\": []}"));
        JSONAssert.assertEquals("""
                [{"version": 1, "type": "CORRECTION", "reviewer": "Ana López", "reason": null,
                  "createdAt": "2026-12-09T09:30:00.123456Z",
                  "changes": [{"op": "SET", "path": "total", "previousValue": "180.00", "newValue": "181.50",
                               "removedEntry": null}]}]""",
                MAPPER.writeValueAsString(body.at("/review/history")), JSONCompareMode.STRICT);
        JSONAssert.assertEquals(body(result), body(get(DOCUMENTS + "/" + id)), JSONCompareMode.STRICT);
        assertThat(fakes.classifier().invocationCount()).isEqualTo(1);
        assertThat(fakes.extractor().invocationCount()).isEqualTo(1);
    }

    // Spec: document-api / Requirement: Rutas de revisión / Scenario: Vaciar, añadir y borrar en una petición
    @Test
    void vaciarAnadirYBorrarEnUnaPeticion() throws Exception {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "dueDate", "27/12/2026", 1, "Fecha: 27/11/2026");
        ObjectNode line = RawFixtures.object("description", null, "quantity", null, "unitPrice", null, "amount", null);
        line.set("description", RawFixtures.field("Portes", 1, "Tornillos M6"));
        RawFixtures.array(raw, "lines").add(line);
        fakes.extractor(new FakeDocumentExtractor(raw));
        String id = uploadInvoice();

        JsonNode body = assertOk(review(id, "corrections", correction(0,
                "{\"op\": \"SET\", \"path\": \"dueDate\", \"value\": null}", "{\"op\": \"ADD\", \"path\": \"lines\"}",
                "{\"op\": \"REMOVE\", \"path\": \"lines[2]\"}")));

        assertThat(body.at("/review/version").intValue()).isEqualTo(1);
        assertThat(body.at("/review/correctedPaths")).isEqualTo(MAPPER.readTree("[\"dueDate\"]"));
        assertThat(body.at("/review/extraction/fields/dueDate")).isEqualTo(MAPPER.readTree(ABSENT));
        JsonNode lines = body.at("/review/extraction/fields/lines");
        assertThat(lines.size()).isEqualTo(3);
        assertThat(lines.get(2).size()).isEqualTo(4);
        assertThat(lines.get(2).valueStream())
                .allSatisfy(field -> assertThat(field).isEqualTo(MAPPER.readTree(ABSENT)));
        JSONAssert.assertEquals("""
                [{"op": "SET", "path": "dueDate", "previousValue": "2026-12-27", "newValue": null,
                  "removedEntry": null},
                 {"op": "ADD", "path": "lines", "previousValue": null, "newValue": null, "removedEntry": null},
                 {"op": "REMOVE", "path": "lines[2]", "previousValue": null, "newValue": null,
                  "removedEntry": {"description": "Portes", "quantity": null, "unitPrice": null, "amount": null}}]""",
                MAPPER.writeValueAsString(body.at("/review/history/0/changes")), JSONCompareMode.STRICT);
    }

    // Spec: document-api / Requirement: Revisión en la respuesta de un documento / Scenario: Volver a subir un documento revisado
    @Test
    void volverASubirUnDocumentoRevisado() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        String id = upload(pdf, "factura.pdf");
        assertOk(review(id, "corrections", correction(0, setCurrency())));
        assertOk(review(id, "approval", "{\"version\": 1, \"reviewer\": \"Ana López\"}"));

        MvcTestResult result = send(pdf, "factura.pdf");

        JsonNode body = assertOk(result);
        assertThat(body.get("id").stringValue()).isEqualTo(id);
        assertThat(body.at("/review/status").stringValue()).isEqualTo("APPROVED");
        assertThat(body.at("/review/version").intValue()).isEqualTo(2);
        assertThat(body.at("/review/extraction/fields/currency/value").stringValue()).isEqualTo("EUR");
        assertThat(fakes.classifier().invocationCount()).isEqualTo(1);
        assertThat(fakes.extractor().invocationCount()).isEqualTo(1);
    }

    // --- Errores de la revisión ---

    // Spec: document-api / Requirement: Errores de la revisión / Scenario: Errores por campo en los dos idiomas
    @Test
    void erroresPorCampoEnLosDosIdiomas() {
        String id = uploadInvoice();
        String request = "{\"version\": 0, \"reviewer\": \" \", \"changes\": ["
                + "{\"op\": \"SET\", \"path\": \"total\", \"value\": \"987,65\"},"
                + " {\"op\": \"SET\", \"path\": \"totales\", \"value\": \"1\"}]}";

        MvcTestResult spanish = review(id, "corrections", request);
        MvcTestResult english = mvc.post().uri(DOCUMENTS + "/" + id + "/review/corrections")
                .contentType(MediaType.APPLICATION_JSON).content(request).header("Accept-Language", "en").exchange();

        assertProblem(spanish, 422, "invalid-review");
        DocumentControllerTest.assertProblemEn(english, 422, "invalid-review",
                DOCUMENTS + "/" + id + "/review/corrections");
        for (MvcTestResult result : List.of(spanish, english)) {
            List<JsonNode> errors = json(result).get("errors").valueStream().toList();
            assertThat(errors).allSatisfy(error ->
                    assertThat(error.propertyNames()).containsExactly("field", "code", "message"));
            assertThat(errors).extracting(error -> error.get("field").stringValue())
                    .containsExactly("reviewer", "changes[0].value", "changes[1].path");
            assertThat(errors).extracting(error -> error.get("code").stringValue())
                    .containsExactly("REQUIRED", "INVALID_FORMAT", "UNKNOWN_PATH");
            assertThat(body(result)).doesNotContain("987,65", "totales");
        }
        assertThat(json(spanish).at("/errors/0/message").stringValue()).isEqualTo("Falta este dato.");
        assertThat(json(spanish).at("/errors/2/message").stringValue())
                .isEqualTo("La ruta no existe en este documento.");
        assertThat(json(english).at("/errors/0/message").stringValue()).isEqualTo("This value is required.");
        assertThat(json(english).at("/errors/2/message").stringValue())
                .isEqualTo("The path does not exist in this document.");
    }

    // Spec: document-api / Requirement: Errores de la revisión / Scenario: Conflictos
    @Test
    void conflictos() {
        String invoice = uploadInvoice();
        String blank = uploadBlank();
        String contract = uploadContract();
        assertOk(review(contract, "rejection",
                "{\"version\": 0, \"reviewer\": \"Ana López\", \"reason\": \"No es una factura\"}"));

        JsonNode version = assertProblem(review(invoice, "approval",
                "{\"version\": 3, \"reviewer\": \"Ana López\"}"), 409, "version-conflict");
        JsonNode withoutExtraction = assertProblem(review(blank, "approval",
                "{\"version\": 0, \"reviewer\": \"Ana López\"}"), 409, "document-without-extraction");
        JsonNode closed = assertProblem(review(contract, "approval",
                "{\"version\": 0, \"reviewer\": \"Ana López\"}"), 409, "review-closed");

        assertThat(version.get("title").stringValue()).isEqualTo("El documento ha cambiado");
        assertThat(withoutExtraction.get("title").stringValue()).isEqualTo("Documento sin datos extraídos");
        assertThat(closed.get("title").stringValue()).isEqualTo("Revisión cerrada");
    }

    // Spec: document-api / Requirement: Errores de la revisión / Scenario: Cuerpo que no es JSON y documento inexistente
    @Test
    void cuerpoQueNoEsJsonYDocumentoInexistente() {
        MvcTestResult text = mvc.post().uri(DOCUMENTS + "/" + UNKNOWN_ID + "/review/approval")
                .contentType(MediaType.TEXT_PLAIN).content("version=0").exchange();

        JsonNode problem = assertProblem(text, 415, "json-required");
        assertThat(problem.get("detail").stringValue()).isEqualTo("La petición debe enviarse como application/json.");
        String approval = "{\"version\": 0, \"reviewer\": \"Ana López\"}";
        assertProblem(review(UNKNOWN_ID, "approval", approval), 404, "document-not-found");
        assertProblem(review("abc", "approval", approval), 404, "document-not-found");
    }

    // Spec: document-api / Requirement: Errores de la revisión
    @Test
    void sinTipoDeContenidoOConUnoMalFormadoTambienEsUn415() {
        String path = DOCUMENTS + "/" + UNKNOWN_ID + "/review/approval";

        assertProblem(mvc.post().uri(path).content("{}").exchange(), 415, "json-required");
        assertProblem(mvc.post().uri(path).header("Content-Type", "json").content("{}").exchange(), 415,
                "json-required");
    }

    // Spec: document-api / Requirement: Errores de la revisión / Scenario: Prioridad entre errores
    @Test
    void prioridadEntreErrores() {
        String invoice = uploadInvoice();
        assertOk(review(invoice, "corrections", correction(0, setCurrency())));
        String blank = uploadBlank();

        assertProblem(review(UNKNOWN_ID, "approval", "{\"version\": 0"), 400, "invalid-json");
        assertProblem(review(blank, "approval", "{\"version\": 3, \"reviewer\": \"\"}"), 409,
                "document-without-extraction");
        assertProblem(review(invoice, "approval", "{\"version\": 0, \"reviewer\": \"\"}"), 409, "version-conflict");
    }

    // --- Forma del cuerpo de la revisión ---

    private void assertInvalidJson(String id, String action, String request) {
        MvcTestResult result = review(id, action, request);

        assertThat(result.getResponse().getStatus()).as(request).isEqualTo(400);
        JsonNode problem = assertProblem(result, 400, "invalid-json");
        assertThat(problem.propertyNames())
                .containsExactlyInAnyOrder("type", "title", "status", "detail", "instance");
        assertThat(body(result)).doesNotContain("Ana Secreta");
    }

    // Spec: document-api / Requirement: Forma del cuerpo de la revisión / Scenario: Version, nombre y cuerpo con otra forma
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void versionNombreYCuerpoConOtraForma(CapturedOutput output) {
        String id = uploadInvoice();
        String rest = "\"reviewer\": \"Ana Secreta\", \"changes\": [" + setCurrency() + "]}";
        String valid = "{\"version\": 0, " + rest;
        List<String> requests = new ArrayList<>();
        requests.add("{" + rest);
        for (String version : List.of("null", "\"0\"", "0.9", "-1")) {
            requests.add("{\"version\": " + version + ", " + rest);
        }
        requests.add(valid.replace("\"Ana Secreta\"", "123"));
        requests.add(valid.replace("{\"version\": 0, ", "{\"version\": 0, \"reviwer\": \"Ana Secreta\", "));
        requests.add(valid.replace("{\"version\": 0, ", "{\"version\": 0, \"version\": 0, "));
        requests.add(valid.substring(0, valid.length() - 1));
        requests.add("null");

        requests.forEach(request -> assertInvalidJson(id, "corrections", request));

        assertThat(currentVersion(id)).isZero();
        assertThat(output.getAll()).doesNotContain("Ana Secreta");
        // El cuerpo del que salen todos los demás sí es válido.
        assertOk(review(id, "corrections", valid));
    }

    // Spec: document-api / Requirement: Forma del cuerpo de la revisión / Scenario: Cambios con otra forma
    @Test
    void cambiosConOtraForma() {
        String id = uploadInvoice();
        List<String> requests = new ArrayList<>();
        requests.add("{\"version\": 0, \"reviewer\": \"Ana López\"}");
        for (String changes : List.of("null", "{}", "[null]")) {
            requests.add("{\"version\": 0, \"reviewer\": \"Ana López\", \"changes\": " + changes + "}");
        }
        for (String change : List.of(
                "{\"path\": \"total\", \"value\": \"181.50\"}",
                "{\"op\": \"SET\", \"value\": \"181.50\"}",
                "{\"op\": \"DELETE\", \"path\": \"total\"}",
                "{\"op\": \"SET\", \"path\": \"total\"}",
                "{\"op\": \"SET\", \"path\": \"total\", \"value\": 181.5}",
                "{\"op\": \"ADD\", \"path\": \"lines\", \"value\": null}",
                "{\"op\": \"REMOVE\", \"path\": \"lines[0]\", \"value\": \"x\"}")) {
            requests.add(correction(0, change));
        }

        requests.forEach(request -> assertInvalidJson(id, "corrections", request));

        assertThat(currentVersion(id)).isZero();
    }

    // Spec: document-api / Requirement: Forma del cuerpo de la revisión
    @Test
    void otrasFormasQueNoSeConvierten() {
        String id = uploadInvoice();
        for (String request : List.of("", "[]", "\"x\"", "{\"version\": \"\", \"reviewer\": \"Ana\"}",
                "{\"version\": true, \"reviewer\": \"Ana\"}", "{\"version\": [0], \"reviewer\": \"Ana\"}",
                "{\"version\": 2147483648, \"reviewer\": \"Ana\"}",
                "{\"version\": 99999999999999999999, \"reviewer\": \"Ana\"}",
                "{\"version\": 0, \"reviewer\": true}", "{\"version\": 0, \"reviewer\": 1.5}",
                "{\"version\": 0, \"reviewer\": [\"Ana\"]}", "{\"version\": 0, \"reviewer\": {}}",
                "{\"version\": 0, \"reviewer\": \"Ana\", \"reason\": 1}",
                "{\"version\": 0, \"reviewer\": \"Ana\", \"changes\": []}",
                "{\"version\": 0, \"reviewer\": \"Ana\"} {}")) {
            assertInvalidJson(id, "approval", request);
        }
        for (String change : List.of("\"SET\"", "{\"op\": 0, \"path\": \"total\", \"value\": \"1\"}",
                "{\"op\": \"set\", \"path\": \"total\", \"value\": \"1\"}",
                "{\"op\": \"\", \"path\": \"total\", \"value\": \"1\"}",
                "{\"op\": \"SET\", \"path\": 1, \"value\": \"1\"}",
                "{\"op\": \"SET\", \"path\": \"total\", \"value\": {\"a\": 1}}",
                "{\"op\": \"SET\", \"path\": \"total\", \"value\": \"1\", \"valueValid\": true}",
                "{\"op\": \"SET\", \"path\": \"total\", \"value\": \"1\", \"value\": \"2\"}")) {
            assertInvalidJson(id, "corrections", correction(0, change));
        }
        assertThat(currentVersion(id)).isZero();
    }

    // Spec: document-api / Requirement: Forma del cuerpo de la revisión
    @Test
    void queFalteElNombreOElMotivoNoEsUnErrorDeForma() {
        String id = uploadInvoice();

        JsonNode problem = assertProblem(review(id, "rejection", "{\"version\": 0}"), 422, "invalid-review");

        assertThat(problem.get("errors").valueStream().map(error -> error.get("field").stringValue()))
                .containsExactly("reviewer", "reason");
    }

    // --- Lista de documentos ---

    // Spec: document-api / Requirement: Lista de documentos / Scenario: Documentos pendientes
    @Test
    void documentosPendientes() throws Exception {
        uploadInvoice();
        String blank = uploadBlank();

        MvcTestResult result = get(DOCUMENTS + "?reviewStatus=PENDING");

        assertOk(result);
        JSONAssert.assertEquals("""
                {"items": [{"id": "%s", "fileName": "blanco.pdf", "createdAt": "2026-12-02T10:00:00Z",
                            "pageCount": 2, "status": "NEEDS_REVIEW", "outcome": "NO_TEXT", "documentType": null,
                            "reviewStatus": "PENDING", "llm": {"calls": []}}],
                 "page": 0, "size": 20, "totalItems": 1}""".formatted(blank), body(result), JSONCompareMode.STRICT);

        assertOk(review(blank, "rejection",
                "{\"version\": 0, \"reviewer\": \"Ana López\", \"reason\": \"Página en blanco\"}"));

        JsonNode pending = assertOk(get(DOCUMENTS + "?reviewStatus=PENDING"));
        assertThat(pending.get("items")).isEqualTo(MAPPER.readTree("[]"));
        assertThat(pending.get("totalItems").intValue()).isZero();
        JsonNode rejected = assertOk(get(DOCUMENTS + "?reviewStatus=REJECTED"));
        assertThat(rejected.get("totalItems").intValue()).isEqualTo(1);
        assertThat(rejected.at("/items/0/id").stringValue()).isEqualTo(blank);
    }

    // Spec: document-api / Requirement: Lista de documentos / Scenario: Página fuera de rango
    @Test
    void paginaFueraDeRango() {
        uploadInvoice();

        JsonNode body = assertOk(get(DOCUMENTS + "?page=5&size=100"));

        assertThat(body).isEqualTo(MAPPER.readTree("{\"items\": [], \"page\": 5, \"size\": 100, \"totalItems\": 1}"));
        assertOk(get(DOCUMENTS + "?page=100000&size=1"));
    }

    // Spec: document-api / Requirement: Lista de documentos / Scenario: Parámetros no válidos
    @Test
    void parametrosNoValidos() {
        for (String query : List.of("reviewStatus=pending", "reviewStatus=VALID", "reviewStatus=", "page=-1",
                "page=100001", "page=abc", "size=0", "size=101", "page=", "size=99999999999")) {
            assertProblem(get(DOCUMENTS + "?" + query), 400, "invalid-parameter");
        }
    }

    // Spec: document-api / Requirement: Modelos de IA en la lista / Scenario: Factura con dos modelos y contrato solo clasificado
    @Test
    void facturaConDosModelosYContratoSoloClasificado() throws Exception {
        String invoice = uploadInvoice();
        String contract = uploadContract();

        JsonNode body = assertOk(get(DOCUMENTS));

        assertThat(body.get("totalItems").intValue()).isEqualTo(2);
        JSONAssert.assertEquals("""
                {"calls": [{"stage": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5"},
                           {"stage": "EXTRACTION", "provider": "anthropic", "model": "claude-opus-5-5"}]}""",
                llmOf(body, invoice), JSONCompareMode.STRICT);
        JSONAssert.assertEquals("""
                {"calls": [{"stage": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5"}]}""",
                llmOf(body, contract), JSONCompareMode.STRICT);
    }

    private static String llmOf(JsonNode list, String id) {
        return list.get("items").valueStream().filter(item -> item.get("id").stringValue().equals(id))
                .map(item -> MAPPER.writeValueAsString(item.get("llm"))).findFirst().orElseThrow();
    }

    // --- Descarga del PDF ---

    // Spec: document-api / Requirement: Descarga del PDF / Scenario: PDF de una factura
    @Test
    void pdfDeUnaFactura() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        String path = DOCUMENTS + "/" + upload(pdf, "factura.pdf") + "/content";

        for (MvcTestResult result : List.of(get(path), mvc.get().uri(path).accept(MediaType.TEXT_HTML).exchange())) {
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(pdf);
            assertThat(result.getResponse().getContentType()).isEqualTo("application/pdf");
            assertThat(result.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
            assertThat(result.getResponse().getHeader("Content-Disposition")).startsWith("inline")
                    .contains("filename*=UTF-8''factura.pdf");
        }
    }

    // Spec: document-api / Requirement: Descarga del PDF / Scenario: PDF de un documento inexistente
    @Test
    void pdfDeUnDocumentoInexistente() {
        for (String id : List.of(UNKNOWN_ID, "abc")) {
            assertProblem(get(DOCUMENTS + "/" + id + "/content"), 404, "document-not-found");
        }
    }
}
