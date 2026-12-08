package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentService;
import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TestPdfs;
import com.docintel.review.ReviewService;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * «La API de prueba»: el controlador y su advice con MockMvc y un {@link DocumentPipeline} real (procesado real, OCR
 * falso, clasificador y extractor falsos, recreados en cada test). Ningún test llama a un LLM real.
 */
@WebMvcTest(DocumentController.class)
class DocumentControllerTest {

    static final JsonMapper MAPPER = JsonMapper.builder().build();
    static final String URI_PATH = "/api/documents";

    @TestConfiguration
    static class ApiTestConfiguration {

        @Bean
        PipelineFakes pipelineFakes() {
            return new PipelineFakes();
        }

        @Bean
        ProcessingProperties processingProperties() {
            return ProcessingProperties.defaults();
        }

        @Bean
        DocumentService documentService(PipelineFakes fakes, ProcessingProperties processing) {
            return fakes.service(processing);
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

    static MockMultipartFile file(byte[] content, String fileName) {
        return new MockMultipartFile("file", fileName, "application/pdf", content);
    }

    private MvcTestResult send(byte[] content, String fileName) {
        return mvc.post().uri(URI_PATH).multipart().file(file(content, fileName)).exchange();
    }

    private MvcTestResult sendInvoice() {
        return send(PipelineFixtures.invoicePdf(), "factura.pdf");
    }

    static String body(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    static JsonNode json(MvcTestResult result) {
        return MAPPER.readTree(body(result));
    }

    /** Comprueba un Problem Details: estado, tipo de contenido, {@code type}, textos fijos e {@code instance}. */
    static JsonNode assertProblem(MvcTestResult result, int status, String slug) {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        JsonNode problem = json(result);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:" + slug);
        assertThat(problem.get("status").intValue()).isEqualTo(status);
        assertThat(problem.get("title").stringValue()).isEqualTo(ProblemTexts.of(slug).title());
        assertThat(problem.get("detail").stringValue()).isEqualTo(ProblemTexts.of(slug).detail());
        assertThat(problem.get("instance").stringValue()).isEqualTo(URI_PATH);
        return problem;
    }

    /** Como {@link #assertProblem}, con los textos de {@code messages_en.properties}. */
    static JsonNode assertProblemEn(MvcTestResult result, int status, String slug, String instance) {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        JsonNode problem = json(result);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:" + slug);
        assertThat(problem.get("status").intValue()).isEqualTo(status);
        assertThat(problem.get("title").stringValue()).isEqualTo(ProblemTexts.en(slug).title());
        assertThat(problem.get("detail").stringValue()).isEqualTo(ProblemTexts.en(slug).detail());
        assertThat(problem.get("instance").stringValue()).isEqualTo(instance);
        return problem;
    }

    private MvcTestResult sendInvoiceIn(String acceptLanguage) {
        return mvc.post().uri(URI_PATH).multipart().file(file(PipelineFixtures.invoicePdf(), "factura.pdf"))
                .header("Accept-Language", acceptLanguage).exchange();
    }

    private MvcTestResult sendJson(String acceptLanguage) {
        var request = mvc.post().uri(URI_PATH).contentType(MediaType.APPLICATION_JSON)
                .content("{\"file\": \"factura.pdf\"}");
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return request.exchange();
    }

    private static ExtractionFailedException failure(ExtractionFailureReason reason, String message) {
        return new ExtractionFailedException(reason, message, null);
    }

    // Spec: document-api / Requirement: Endpoint de procesamiento de documentos / Scenario: Factura válida
    @Test
    void facturaValida() throws Exception {
        byte[] pdf = PipelineFixtures.invoicePdf();

        MvcTestResult result = send(pdf, "factura.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_JSON);
        ObjectNode actual = (ObjectNode) json(result);
        actual.remove("id");
        actual.remove("review");
        ObjectNode expected = (ObjectNode) MAPPER.readTree(
                TestResources.read("document-api/invoice-f-2026-001.response.json"));
        ObjectNode processing = (ObjectNode) actual.get("processing");
        assertThat(processing.get("sizeBytes").longValue()).isEqualTo(pdf.length);
        assertThat(processing.get("durationMillis").isIntegralNumber()).isTrue();
        assertThat(processing.get("durationMillis").longValue()).isNotNegative();
        processing.set("sizeBytes", expected.at("/processing/sizeBytes"));
        processing.set("durationMillis", expected.at("/processing/durationMillis"));
        JSONAssert.assertEquals(MAPPER.writeValueAsString(expected), MAPPER.writeValueAsString(actual),
                JSONCompareMode.STRICT);
        JsonNode body = json(result);
        assertThat(body.get("status").stringValue()).isEqualTo("VALID");
        assertThat(body.get("outcome").stringValue()).isEqualTo("EXTRACTED");
        assertThat(body.get("documentType").stringValue()).isEqualTo("INVOICE");
        assertThat(body.at("/extraction/fields/total"))
                .isEqualTo(MAPPER.readTree("{\"value\": \"181.50\", \"page\": 1, \"quote\": \"TOTAL 181,50\"}"));
        assertThat(body.at("/llm/totalEstimatedCostUsd").stringValue()).isEqualTo("0.011925");
    }

    // Spec: document-api / Requirement: Contrato JSON de la respuesta / Scenario: Valores tipados de la factura
    @Test
    void valoresTipadosDeLaFactura() {
        JsonNode body = json(sendInvoice());

        assertThat(body.at("/extraction/fields/issueDate/value").isString()).isTrue();
        assertThat(body.at("/extraction/fields/issueDate/value").stringValue()).isEqualTo("2026-11-27");
        assertThat(body.at("/extraction/fields/taxableBase/value").stringValue()).isEqualTo("150.00");
        assertThat(body.at("/extraction/fields/lines/0/quantity/value").stringValue()).isEqualTo("100");
        assertThat(body.at("/extraction/fields/taxBreakdown/0/rate/value").stringValue()).isEqualTo("21");
        assertThat(body.at("/extraction/fields/series"))
                .isEqualTo(MAPPER.readTree("{\"value\": null, \"page\": null, \"quote\": null}"));
        assertThat(body.at("/llm/calls/0/estimatedCostUsd").stringValue()).isEqualTo("0.000125");
        assertThat(body.at("/llm/calls/1/estimatedCostUsd").stringValue()).isEqualTo("0.0118");
    }

    // Spec: document-api / Requirement: Contrato JSON de la respuesta / Scenario: Importe con muchas cifras sin perder precisión
    @Test
    void importeConMuchasCifrasSinPerderPrecision() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "1.234.567.890,12", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));

        JsonNode body = json(sendInvoice());

        assertThat(body.at("/extraction/fields/total/value").isString()).isTrue();
        assertThat(body.at("/extraction/fields/total/value").stringValue()).isEqualTo("1234567890.12");
    }

    // Spec: document-api / Requirement: Contrato JSON de la respuesta / Scenario: Valores tipados del albarán
    @Test
    void valoresTipadosDelAlbaran() {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.DELIVERY_NOTE));
        fakes.extractor(FakeDocumentExtractor.fromFixture(RawFixtures.DELIVERY_NOTE_ALB_0457));

        JsonNode body = json(send(PipelineFixtures.deliveryNotePdf(), "albaran.pdf"));

        assertThat(body.at("/extraction/type").stringValue()).isEqualTo("DELIVERY_NOTE");
        assertThat(body.at("/extraction/fields/number/value").stringValue()).isEqualTo("ALB-0457");
        assertThat(body.at("/extraction/fields/packageCount"))
                .isEqualTo(MAPPER.readTree("{\"value\": 3, \"page\": 1, \"quote\": \"Bultos: 3\"}"));
        assertThat(body.at("/extraction/fields/packageCount/value").isIntegralNumber()).isTrue();
        assertThat(body.at("/extraction/fields/receiptSignaturePresent"))
                .isEqualTo(MAPPER.readTree("{\"value\": true, \"page\": 1, \"quote\": \"Recibí conforme\"}"));
        assertThat(body.at("/extraction/fields/receiptSignaturePresent/value").isBoolean()).isTrue();
        assertThat(body.at("/extraction/fields/date/value").stringValue()).isEqualTo("2026-11-03");
        assertThat(body.at("/extraction/fields/totalWeight/value").stringValue()).isEqualTo("12.5");
        assertThat(body.at("/extraction/fields/supplier").propertyNames()).containsExactly("name", "taxId");
        assertThat(body.at("/extraction/fields/lines/0").propertyNames())
                .containsExactly("articleCode", "description", "quantity", "unit", "unitPrice", "amount");
    }

    // Spec: document-api / Requirement: Contrato JSON de la respuesta / Scenario: Hallazgos, incidencias y avisos en la respuesta
    @Test
    void hallazgosIncidenciasYAvisosEnLaRespuesta() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        RawFixtures.set(raw, "issueDate", "31/02/2026", 1, "Fecha: 27/11/2026");
        fakes.extractor(new FakeDocumentExtractor(raw));
        byte[] pdf = TestPdfs.builder()
                .nativePage(PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001))
                .scannedPage("TOTAL 181,50")
                .build();

        JsonNode body = json(send(pdf, "factura.pdf"));

        assertThat(body.get("status").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(body.at("/validation/decision").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(body.at("/validation/findings").valueStream())
                .anySatisfy(finding -> {
                    assertThat(finding.get("code").stringValue()).isEqualTo("TOTAL_INCOHERENTE");
                    assertThat(finding.get("severity").stringValue()).isEqualTo("ERROR");
                    assertThat(finding.get("path").stringValue()).isEqualTo("total");
                    assertThat(finding.get("message").isString()).isTrue();
                });
        assertThat(body.at("/extraction/formatIssues").valueStream().toList()).contains(MAPPER.readTree(
                "{\"path\": \"issueDate\", \"rawValue\": \"31/02/2026\", \"page\": 1,"
                        + " \"quote\": \"Fecha: 27/11/2026\"}"));
        JsonNode warnings = body.at("/processing/warnings");
        assertThat(warnings.size()).isEqualTo(1);
        assertThat(warnings.get(0).get("code").stringValue()).isEqualTo("OCR_UNAVAILABLE");
        assertThat(warnings.get(0).get("page").intValue()).isEqualTo(2);
        assertThat(warnings.get(0).get("message").stringValue()).isNotBlank();
        assertThat(warnings.get(0).propertyNames()).containsExactly("code", "page", "message");
        assertThat(body.at("/processing/ocrPages")).isEqualTo(MAPPER.readTree("[2]"));
    }

    // Spec: document-api / Requirement: Contrato JSON de la respuesta / Scenario: Sin texto de las páginas
    @Test
    void sinTextoDeLasPaginas() {
        String body = body(sendInvoice());

        assertThat(PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001)).contains("Concepto");
        assertThat(body).doesNotContain("Concepto");
    }

    // Spec: document-api / Requirement: Estados de negocio sin error HTTP / Scenario: Contrato no soportado
    @Test
    void contratoNoSoportado() {
        String reason = "Contrato de arrendamiento, no es factura ni albarán";
        fakes.classifier(FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED), reason));

        MvcTestResult result = send(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), "contrato.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode body = json(result);
        assertThat(body.get("status").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("outcome").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("documentType").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("classification")).isEqualTo(MAPPER.readTree(
                "{\"candidates\": [\"UNSUPPORTED\"], \"reason\": \"" + reason + "\"}"));
        assertThat(body.get("extraction").isNull()).isTrue();
        assertThat(body.get("validation").isNull()).isTrue();
    }

    // Spec: document-api / Requirement: Estados de negocio sin error HTTP / Scenario: Documento ambiguo
    @Test
    void documentoAmbiguo() {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE));

        MvcTestResult result = send(TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77"), "dudoso.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode body = json(result);
        assertThat(body.get("status").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(body.get("outcome").stringValue()).isEqualTo("AMBIGUOUS");
        assertThat(body.get("documentType").isNull()).isTrue();
        assertThat(body.at("/classification/candidates")).isEqualTo(MAPPER.readTree("[\"INVOICE\", \"DELIVERY_NOTE\"]"));
        assertThat(body.get("extraction").isNull()).isTrue();
        assertThat(body.get("validation").isNull()).isTrue();
    }

    // Spec: document-api / Requirement: Estados de negocio sin error HTTP / Scenario: Documento sin texto
    @Test
    void documentoSinTexto() {
        MvcTestResult result = send(TestPdfs.blank(2), "blanco.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode body = json(result);
        assertThat(body.get("status").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(body.get("outcome").stringValue()).isEqualTo("NO_TEXT");
        assertThat(body.get("documentType").isNull()).isTrue();
        assertThat(body.get("classification").isNull()).isTrue();
        assertThat(body.get("extraction").isNull()).isTrue();
        assertThat(body.get("validation").isNull()).isTrue();
        assertThat(body.get("llm")).isEqualTo(MAPPER.readTree("{\"calls\": [], \"totalInputTokens\": 0,"
                + " \"totalOutputTokens\": 0, \"totalLatencyMillis\": 0, \"totalEstimatedCostUsd\": \"0\"}"));
        JsonNode warnings = body.at("/processing/warnings");
        JsonNode last = warnings.get(warnings.size() - 1);
        assertThat(last.get("code").stringValue()).isEqualTo("NO_TEXT_IN_DOCUMENT");
        assertThat(last.get("page").isNull()).isTrue();
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Errores como Problem Details / Scenario: Falta la parte file
    @Test
    void faltaLaParteFile() {
        MvcTestResult result = mvc.post().uri(URI_PATH).multipart()
                .file(new MockMultipartFile("documento", "factura.pdf", "application/pdf",
                        PipelineFixtures.invoicePdf()))
                .exchange();

        assertProblem(result, 400, "invalid-request");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Errores como Problem Details / Scenario: Petición que no es multipart
    @Test
    void peticionQueNoEsMultipart() {
        MvcTestResult result = mvc.post().uri(URI_PATH).contentType(MediaType.APPLICATION_JSON)
                .content("{\"file\": \"factura.pdf\"}").exchange();

        assertProblem(result, 415, "unsupported-media-type");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Errores como Problem Details
    @Test
    void multipartExceptionGenericaDa400() {
        DocumentApiExceptionHandler handler = new DocumentApiExceptionHandler(
                new org.springframework.context.support.StaticMessageSource() {
                    {
                        ProblemTexts.BY_SLUG.forEach((slug, texts) -> {
                            addMessage("problem." + slug + ".title", java.util.Locale.of("es"), texts.title());
                            addMessage("problem." + slug + ".detail", java.util.Locale.of("es"), texts.detail());
                        });
                    }
                });
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest("POST", URI_PATH);

        // Sin DispatcherServlet, el idioma de la petición se fija a mano (el advice lo lee de LocaleContextHolder).
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.of("es"));
        org.springframework.http.ResponseEntity<org.springframework.http.ProblemDetail> response;
        try {
            response = handler.handleMultipart(
                    new org.springframework.web.multipart.MultipartException("boundary roto"),
                    new org.springframework.web.context.request.ServletWebRequest(request));
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().getType().toString()).isEqualTo("urn:docintel:problem:invalid-request");
        assertThat(response.getBody().getDetail()).isEqualTo(ProblemTexts.of("invalid-request").detail());
        assertThat(response.getBody().getInstance().toString()).isEqualTo(URI_PATH);
    }

    // Spec: document-api / Requirement: Fichero no procesable / Scenario: Rechazos del PDF
    @Test
    void rechazosDelPdf() {
        byte[] unreadable = Arrays.copyOf("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII), 9 + 1000);
        List<Object[]> cases = List.of(
                new Object[] {PipelineFixtures.zipLikeBytes(), "file-not-a-pdf", "NOT_A_PDF"},
                new Object[] {TestPdfs.builder().nativePage("FACTURA").buildEncrypted("secreta", "propietario"),
                        "file-encrypted", "ENCRYPTED"},
                new Object[] {unreadable, "file-unreadable", "UNREADABLE"},
                new Object[] {TestPdfs.noPages(), "file-no-pages", "NO_PAGES"},
                new Object[] {TestPdfs.blank(51), "file-too-many-pages", "TOO_MANY_PAGES"});

        for (Object[] testCase : cases) {
            MvcTestResult result = send((byte[]) testCase[0], "factura.pdf");

            JsonNode problem = assertProblem(result, 422, (String) testCase[1]);
            assertThat(problem.get("code").stringValue()).isEqualTo(testCase[2]);
            assertThat(body(result)).doesNotContain("Exception");
        }
        assertThat(ProblemTexts.of("file-unreadable").detail()).isEqualTo("El PDF está dañado o no se puede leer.");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Fichero no procesable / Scenario: Fichero vacío
    @Test
    void ficheroVacio() {
        MvcTestResult result = send(new byte[0], "factura.pdf");

        JsonNode problem = assertProblem(result, 422, "file-not-a-pdf");
        assertThat(problem.get("code").stringValue()).isEqualTo("NOT_A_PDF");
        assertThat(problem.get("detail").stringValue())
                .isEqualTo("El fichero no empieza por la firma %PDF- de un documento PDF.");
    }

    // Spec: document-api / Requirement: Fallos del proveedor de LLM / Scenario: Tabla de motivos
    @Test
    void tablaDeMotivos() {
        String providerMessage = "La API de Anthropic respondió HTTP 404 (not_found_error): model: claude-inexistente-1";
        int[] expectedStatus = {503, 502, 502, 503, 503, 504, 502, 502, 502, 502};
        String[] expectedSlug = {"llm-not-configured", "llm-authentication-failed", "llm-request-rejected",
                "llm-rate-limited", "llm-provider-unavailable", "llm-timeout", "llm-truncated", "llm-refused",
                "llm-empty-response", "llm-invalid-response"};
        ExtractionFailureReason[] reasons = ExtractionFailureReason.values();
        assertThat(reasons).hasSize(10);

        for (int i = 0; i < reasons.length; i++) {
            ExtractionFailureReason reason = reasons[i];
            fakes.classifier(FakeDocumentClassifier.failingWith(failure(reason, providerMessage)));

            MvcTestResult result = sendInvoice();

            JsonNode problem = assertProblem(result, expectedStatus[i], expectedSlug[i]);
            assertThat(problem.get("stage").stringValue()).isEqualTo("CLASSIFICATION");
            assertThat(problem.get("reason").stringValue()).isEqualTo(reason.name());
            assertThat(problem.get("retryable").isBoolean()).isTrue();
            assertThat(problem.get("retryable").booleanValue()).isEqualTo(reason.retryable());
            assertThat(body(result)).doesNotContain("claude-inexistente-1", "not_found_error");
        }
        assertThat(ProblemTexts.of("llm-rate-limited").detail())
                .isEqualTo("El proveedor de LLM ha alcanzado su límite de peticiones. Inténtalo más tarde.");
        assertThat(ProblemTexts.of("llm-not-configured").detail())
                .isEqualTo("El servicio no está configurado: falta la clave del proveedor de LLM.");
    }

    // Spec: document-api / Requirement: Fallos del proveedor de LLM / Scenario: Retry-After solo si es reintentable
    @Test
    void retryAfterSoloSiEsReintentable() {
        for (ExtractionFailureReason reason : List.of(ExtractionFailureReason.RATE_LIMITED,
                ExtractionFailureReason.PROVIDER_UNAVAILABLE, ExtractionFailureReason.TIMEOUT)) {
            fakes.classifier(FakeDocumentClassifier.failingWith(failure(reason, "fallo")));

            assertThat(sendInvoice().getResponse().getHeader("Retry-After")).as(reason.name()).isEqualTo("30");
        }
        for (ExtractionFailureReason reason : List.of(ExtractionFailureReason.NOT_CONFIGURED,
                ExtractionFailureReason.REFUSED)) {
            fakes.classifier(FakeDocumentClassifier.failingWith(failure(reason, "fallo")));

            assertThat(sendInvoice().getResponse().getHeaderNames()).as(reason.name()).doesNotContain("Retry-After");
        }
    }

    // Spec: document-api / Requirement: Fallos del proveedor de LLM / Scenario: Fallo en la etapa de extracción
    @Test
    void falloEnLaEtapaDeExtraccion() {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.INVOICE));
        fakes.extractor(FakeDocumentExtractor.failingWith(failure(ExtractionFailureReason.TIMEOUT, "tiempo agotado")));

        MvcTestResult result = sendInvoice();

        JsonNode problem = assertProblem(result, 504, "llm-timeout");
        assertThat(problem.get("stage").stringValue()).isEqualTo("EXTRACTION");
        assertThat(problem.get("reason").stringValue()).isEqualTo("TIMEOUT");
        assertThat(problem.get("retryable").booleanValue()).isTrue();
        assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("30");
    }

    // Spec: document-api / Requirement: Error interno genérico / Scenario: Excepción inesperada en el pipeline
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void excepcionInesperadaEnElPipeline(CapturedOutput output) {
        fakes.classifier(FakeDocumentClassifier.throwing(new IllegalStateException("fallo interno con F-2026/001")));

        MvcTestResult result = sendInvoice();

        JsonNode problem = assertProblem(result, 500, "internal-error");
        assertThat(problem.get("detail").stringValue()).isEqualTo("Error interno al procesar el documento");
        Set<String> keys = new TreeSet<>(problem.propertyNames());
        assertThat(keys).containsExactlyInAnyOrder("type", "title", "status", "detail", "instance");
        assertThat(body(result)).doesNotContain("IllegalStateException", "F-2026/001", "at com.docintel");
        assertThat(output.getAll()).contains("IllegalStateException").doesNotContain("F-2026/001", "\tat ");
    }

    // --- Idioma de la respuesta (add-api-i18n) ---

    // Spec: document-api / Requirement: Idioma de la respuesta / Scenario: Sin cabecera, los textos siguen en español
    @Test
    void sinCabeceraLosTextosSiguenEnEspanol() {
        for (String acceptLanguage : new String[] {null, "fr"}) {
            MvcTestResult result = sendJson(acceptLanguage);

            assertThat(result.getResponse().getStatus()).as(acceptLanguage).isEqualTo(415);
            assertThat(json(result).get("title").stringValue()).as(acceptLanguage)
                    .isEqualTo("Tipo de contenido no admitido");
        }
    }

    // Spec: document-api / Requirement: Idioma de la respuesta / Scenario: Cabecera mal formada en la API
    @Test
    void cabeceraMalFormadaEnLaApi() {
        MvcTestResult result = sendJson("en;q=abc");

        assertThat(result.getResponse().getStatus()).isEqualTo(415);
        assertThat(json(result).get("title").stringValue()).isEqualTo("Tipo de contenido no admitido");
    }

    // Spec: document-api / Requirement: Problem Details en inglés / Scenario: Errores de la petición en inglés
    @Test
    void erroresDeLaPeticionEnIngles() {
        MvcTestResult missingPart = mvc.post().uri(URI_PATH).multipart()
                .file(new MockMultipartFile("documento", "factura.pdf", "application/pdf",
                        PipelineFixtures.invoicePdf()))
                .header("Accept-Language", "en").exchange();
        MvcTestResult notMultipart = sendJson("en");

        JsonNode first = assertProblemEn(missingPart, 400, "invalid-request", URI_PATH);
        assertThat(first.get("title").stringValue()).isEqualTo("Invalid request");
        assertThat(first.get("detail").stringValue())
                .isEqualTo("The request must be multipart/form-data with the PDF file in the 'file' part.");
        JsonNode second = assertProblemEn(notMultipart, 415, "unsupported-media-type", URI_PATH);
        assertThat(second.get("title").stringValue()).isEqualTo("Unsupported content type");
        assertThat(second.get("detail").stringValue()).isEqualTo("The request must be sent as multipart/form-data.");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Problem Details en inglés / Scenario: PDF ilegible en inglés
    @Test
    void pdfIlegibleEnIngles() {
        byte[] unreadable = Arrays.copyOf("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII), 9 + 1000);

        MvcTestResult result = mvc.post().uri(URI_PATH).multipart().file(file(unreadable, "factura.pdf"))
                .header("Accept-Language", "en").exchange();

        JsonNode problem = assertProblemEn(result, 422, "file-unreadable", URI_PATH);
        assertThat(problem.get("code").stringValue()).isEqualTo("UNREADABLE");
        assertThat(problem.get("title").stringValue()).isEqualTo("Unreadable PDF");
        assertThat(problem.get("detail").stringValue()).isEqualTo("The PDF is damaged or cannot be read.");
        assertThat(body(result)).doesNotContain("Exception");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Problem Details en inglés / Scenario: Fallos del LLM en inglés
    @Test
    void fallosDelLlmEnIngles() {
        String providerMessage = "La API de Anthropic respondió HTTP 429";
        Object[][] cases = {
                {ExtractionFailureReason.REFUSED, 502, "llm-refused", "The LLM refused the document",
                        "The model refused to process the document.", null},
                {ExtractionFailureReason.RATE_LIMITED, 503, "llm-rate-limited", "LLM provider rate limit",
                        "The LLM provider has reached its request limit. Try again later.", "30"},
                {ExtractionFailureReason.TIMEOUT, 504, "llm-timeout", "LLM provider timeout",
                        "The LLM provider did not respond in time. Try again later.", "30"}};

        for (Object[] testCase : cases) {
            ExtractionFailureReason reason = (ExtractionFailureReason) testCase[0];
            fakes.classifier(FakeDocumentClassifier.failingWith(failure(reason, providerMessage)));
            MvcTestResult spanish = sendInvoice();
            fakes.classifier(FakeDocumentClassifier.failingWith(failure(reason, providerMessage)));

            MvcTestResult result = sendInvoiceIn("en");

            JsonNode problem = assertProblemEn(result, (int) testCase[1], (String) testCase[2], URI_PATH);
            assertThat(problem.get("title").stringValue()).isEqualTo(testCase[3]);
            assertThat(problem.get("detail").stringValue()).isEqualTo(testCase[4]);
            assertThat(result.getResponse().getHeader("Retry-After")).as(reason.name()).isEqualTo(testCase[5]);
            assertThat(problem.get("stage").stringValue()).isEqualTo("CLASSIFICATION");
            assertThat(problem.get("reason").stringValue()).isEqualTo(reason.name());
            assertThat(problem.get("retryable").booleanValue())
                    .isEqualTo(json(spanish).get("retryable").booleanValue())
                    .isEqualTo(reason.retryable());
            assertThat(body(result)).doesNotContain("Anthropic");
        }
    }

    // Spec: document-api / Requirement: Problem Details en inglés / Scenario: Error interno en inglés
    @Test
    void errorInternoEnIngles() {
        fakes.classifier(FakeDocumentClassifier.throwing(new IllegalStateException("fallo interno con F-2026/001")));

        MvcTestResult result = sendInvoiceIn("en");

        JsonNode problem = assertProblemEn(result, 500, "internal-error", URI_PATH);
        assertThat(problem.get("title").stringValue()).isEqualTo("Internal error");
        assertThat(problem.get("detail").stringValue()).isEqualTo("Internal error while processing the document");
        assertThat(new TreeSet<>(problem.propertyNames()))
                .containsExactlyInAnyOrder("type", "title", "status", "detail", "instance");
    }

    // Spec: document-api / Requirement: Contenido que no se traduce / Scenario: Extensiones de los errores sin traducir
    @Test
    void extensionesDeLosErroresSinTraducir() {
        byte[] encrypted = TestPdfs.builder().nativePage("FACTURA").buildEncrypted("secreta", "propietario");

        MvcTestResult result = mvc.post().uri(URI_PATH).multipart().file(file(encrypted, "factura.pdf"))
                .header("Accept-Language", "en").exchange();

        JsonNode problem = assertProblemEn(result, 422, "file-encrypted", URI_PATH);
        assertThat(problem.get("code").stringValue()).isEqualTo("ENCRYPTED");
        assertThat(problem.get("title").stringValue()).isEqualTo("Password-protected PDF");
        assertThat(problem.get("detail").stringValue()).isEqualTo("The PDF requires a password to be opened.");
    }

    // Spec: document-api / Requirement: Registro en un único idioma / Scenario: Error interno pedido en inglés
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void errorInternoPedidoEnIngles(CapturedOutput output) {
        fakes.classifier(FakeDocumentClassifier.throwing(new IllegalStateException("fallo interno con F-2026/001")));

        MvcTestResult result = sendInvoiceIn("en");

        assertThat(json(result).get("detail").stringValue()).isEqualTo("Internal error while processing the document");
        assertThat(output.getAll()).contains("Error interno al procesar la petición: java.lang.IllegalStateException")
                .doesNotContain("Internal error");
    }

    // --- Cabeceras de idioma ---

    // Spec: document-api / Requirement: Cabeceras de idioma / Scenario: Respuesta 201 en inglés
    @Test
    void respuesta200EnIngles() {
        MvcTestResult result = sendInvoiceIn("en-US,en;q=0.9");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("en");
        assertThat(result.getResponse().getHeaders("Vary")).contains("Accept-Language");
    }

    // Spec: document-api / Requirement: Cabeceras de idioma / Scenario: Error sin cabecera
    @Test
    void errorSinCabecera() {
        MvcTestResult result = sendJson(null);

        assertThat(result.getResponse().getStatus()).isEqualTo(415);
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("es");
        assertThat(result.getResponse().getHeaders("Vary")).contains("Accept-Language");
    }

    // --- 404, 405 y 406 ---

    private MvcTestResult get(String path, String acceptLanguage) {
        var request = mvc.get().uri(path);
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return request.exchange();
    }

    /** {@code DELETE /api/documents}, un método que la colección no admite. */
    private MvcTestResult delete(String acceptLanguage) {
        var request = mvc.delete().uri(URI_PATH);
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return request.exchange();
    }

    /** Métodos de la cabecera {@code Allow}. */
    private static List<String> allowedMethods(MvcTestResult result) {
        return List.of(result.getResponse().getHeader("Allow").split("\\s*,\\s*"));
    }

    private MvcTestResult sendInvoiceAcceptingXml(String acceptLanguage) {
        var request = mvc.post().uri(URI_PATH).multipart().file(file(PipelineFixtures.invoicePdf(), "factura.pdf"))
                .accept(MediaType.APPLICATION_XML);
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return request.exchange();
    }

    private static JsonNode assertSpanishProblem(MvcTestResult result, int status, String slug, String instance) {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        JsonNode problem = json(result);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:" + slug);
        assertThat(problem.get("status").intValue()).isEqualTo(status);
        assertThat(problem.get("title").stringValue()).isEqualTo(ProblemTexts.of(slug).title());
        assertThat(problem.get("detail").stringValue()).isEqualTo(ProblemTexts.of(slug).detail());
        assertThat(problem.get("instance").stringValue()).isEqualTo(instance);
        return problem;
    }

    // Spec: document-api / Requirement: Errores como Problem Details / Scenario: Ruta inexistente
    @Test
    void rutaInexistente() {
        MvcTestResult result = get("/api/inexistente", null);

        JsonNode problem = assertSpanishProblem(result, 404, "not-found", "/api/inexistente");
        assertThat(problem.get("title").stringValue()).isEqualTo("Recurso no encontrado");
        assertThat(problem.get("detail").stringValue()).isEqualTo("La ruta solicitada no existe.");
        assertThat(new TreeSet<>(problem.propertyNames()))
                .containsExactlyInAnyOrder("type", "title", "status", "detail", "instance");
    }

    // Spec: document-api / Requirement: Errores como Problem Details / Scenario: Método no permitido
    @Test
    void metodoNoPermitido() {
        MvcTestResult result = delete(null);

        JsonNode problem = assertSpanishProblem(result, 405, "method-not-allowed", URI_PATH);
        assertThat(problem.get("title").stringValue()).isEqualTo("Método no permitido");
        assertThat(problem.get("detail").stringValue()).isEqualTo("El método HTTP no está permitido en esta ruta.");
        assertThat(allowedMethods(result)).containsExactlyInAnyOrder("GET", "POST");
    }

    // Spec: document-api / Requirement: Errores como Problem Details / Scenario: Formato de respuesta no admitido sin llamar al LLM
    @Test
    void formatoDeRespuestaNoAdmitidoSinLlamarAlLlm() {
        MvcTestResult result = sendInvoiceAcceptingXml(null);

        JsonNode problem = assertSpanishProblem(result, 406, "not-acceptable", URI_PATH);
        assertThat(problem.get("title").stringValue()).isEqualTo("Formato de respuesta no admitido");
        assertThat(problem.get("detail").stringValue()).isEqualTo(
                "La API no puede responder en ninguno de los formatos pedidos en la cabecera Accept.");
        assertThat(fakes.classifier().invocationCount()).isZero();
        assertThat(fakes.extractor().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Errores como Problem Details / Scenario: Ningún error sale con el formato por defecto de Spring
    @Test
    void ningunErrorSaleConElFormatoPorDefectoDeSpring() {
        for (MvcTestResult result : List.of(get("/api/inexistente", null), delete(null),
                sendInvoiceAcceptingXml(null))) {
            String body = body(result);

            assertThat(json(result).get("type").stringValue()).isNotEqualTo("about:blank");
            assertThat(body).doesNotContain("about:blank", "Not Found", "Method Not Allowed", "Not Acceptable",
                    "NoResourceFoundException", "HttpRequestMethodNotSupportedException");
        }
    }

    // Spec: document-api / Requirement: Problem Details en inglés / Scenario: 404, 405 y 406 en inglés
    @Test
    void errores404405Y406EnIngles() {
        MvcTestResult notFound = get("/api/inexistente", "en");
        MvcTestResult notAllowed = delete("en");
        MvcTestResult notAcceptable = sendInvoiceAcceptingXml("en");

        JsonNode first = assertProblemEn(notFound, 404, "not-found", "/api/inexistente");
        assertThat(first.get("title").stringValue()).isEqualTo("Resource not found");
        assertThat(first.get("detail").stringValue()).isEqualTo("The requested path does not exist.");
        JsonNode second = assertProblemEn(notAllowed, 405, "method-not-allowed", URI_PATH);
        assertThat(second.get("title").stringValue()).isEqualTo("Method not allowed");
        assertThat(second.get("detail").stringValue()).isEqualTo("The HTTP method is not allowed on this path.");
        assertThat(allowedMethods(notAllowed)).containsExactlyInAnyOrder("GET", "POST");
        JsonNode third = assertProblemEn(notAcceptable, 406, "not-acceptable", URI_PATH);
        assertThat(third.get("title").stringValue()).isEqualTo("Response format not acceptable");
        assertThat(third.get("detail").stringValue()).isEqualTo(
                "The API cannot respond in any of the formats requested in the Accept header.");
        assertThat(fakes.classifier().invocationCount()).isZero();

        List<MvcTestResult> spanish = List.of(get("/api/inexistente", null), delete(null),
                sendInvoiceAcceptingXml(null));
        List<MvcTestResult> english = List.of(notFound, notAllowed, notAcceptable);
        for (int i = 0; i < english.size(); i++) {
            assertThat(json(english.get(i)).get("type")).isEqualTo(json(spanish.get(i)).get("type"));
            assertThat(json(english.get(i)).get("instance")).isEqualTo(json(spanish.get(i)).get("instance"));
            assertThat(english.get(i).getResponse().getHeader("Content-Language")).isEqualTo("en");
        }
    }

    // Spec: document-api / Requirement: Cabeceras de idioma / Scenario: Idioma no admitido
    @Test
    void idiomaNoAdmitido() {
        MvcTestResult result = get("/api/inexistente", "fr-FR");

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("es");
        assertThat(json(result).get("title").stringValue()).isEqualTo("Recurso no encontrado");
    }

    // Spec: document-api / Requirement: Errores como Problem Details
    @Test
    void noHandlerFoundExceptionDa404() {
        DocumentApiExceptionHandler handler = new DocumentApiExceptionHandler(
                new org.springframework.context.support.StaticMessageSource() {
                    {
                        addMessage("problem.not-found.title", java.util.Locale.of("es"), "Recurso no encontrado");
                        addMessage("problem.not-found.detail", java.util.Locale.of("es"),
                                "La ruta solicitada no existe.");
                    }
                });
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/inexistente");
        org.springframework.context.i18n.LocaleContextHolder.setLocale(java.util.Locale.of("es"));
        org.springframework.http.ResponseEntity<Object> response;
        try {
            response = handler.handleNoHandlerFoundException(
                    new org.springframework.web.servlet.NoHandlerFoundException("GET", "/api/inexistente",
                            new org.springframework.http.HttpHeaders()),
                    new org.springframework.http.HttpHeaders(), org.springframework.http.HttpStatus.NOT_FOUND,
                    new org.springframework.web.context.request.ServletWebRequest(request));
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        var problem = (org.springframework.http.ProblemDetail) response.getBody();
        assertThat(problem.getType().toString()).isEqualTo("urn:docintel:problem:not-found");
        assertThat(problem.getTitle()).isEqualTo("Recurso no encontrado");
        assertThat(problem.getInstance().toString()).isEqualTo("/api/inexistente");
    }

    // --- Mensajes de hallazgos en el idioma de la respuesta ---

    private static JsonNode findingAt(JsonNode body, String code, String path) {
        List<JsonNode> findings = body.at("/validation/findings").valueStream()
                .filter(f -> f.get("code").stringValue().equals(code) && f.get("path").stringValue().equals(path))
                .toList();
        assertThat(findings).as(code + " en " + path).hasSize(1);
        return findings.getFirst();
    }

    // Spec: document-api / Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta / Scenario: Hallazgo con argumentos en los dos idiomas
    @Test
    void hallazgoConArgumentosEnLosDosIdiomas() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));

        JsonNode spanish = json(sendInvoice());
        JsonNode english = json(sendInvoiceIn("en"));

        assertThat(findingAt(spanish, "TOTAL_INCOHERENTE", "total").get("message").stringValue())
                .isEqualTo("El total (180.00) no coincide con base + IVA − IRPF (181.50).");
        assertThat(findingAt(english, "TOTAL_INCOHERENTE", "total").get("message").stringValue())
                .isEqualTo("The total (180.00) does not match base + VAT − withholding (181.50).");
    }

    // Spec: document-api / Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta / Scenario: Argumento con comillas simples y llaves
    @Test
    void argumentoConComillasSimplesYLlaves() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "12'5 {0}", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));

        JsonNode body = json(sendInvoiceIn("en"));

        assertThat(findingAt(body, "FORMATO_INVALIDO", "total").get("message").stringValue())
                .isEqualTo("Value with an invalid format: \"12'5 {0}\".");
    }

    // Spec: document-api / Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta / Scenario: Hallazgo sin argumentos
    @Test
    void hallazgoSinArgumentos() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "number", null, null, null);
        fakes.extractor(new FakeDocumentExtractor(raw));

        JsonNode body = json(sendInvoiceIn("en"));

        assertThat(findingAt(body, "CAMPO_OBLIGATORIO_AUSENTE", "number").get("message").stringValue())
                .isEqualTo("The required field is missing.");
    }

    // --- Mensajes de avisos en el idioma de la respuesta ---

    /** Factura de 2 páginas: la 1 con las líneas de la factura y la 2 escaneada. */
    private static byte[] invoiceWithScannedSecondPage() {
        return TestPdfs.builder()
                .nativePage(PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001))
                .scannedPage("TOTAL 181,50")
                .build();
    }

    private MvcTestResult sendIn(byte[] pdf, String fileName, String acceptLanguage) {
        var request = mvc.post().uri(URI_PATH).multipart().file(file(pdf, fileName));
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return request.exchange();
    }

    // Spec: document-api / Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta / Scenario: Aviso con página sin el detalle del OCR
    @Test
    void avisoConPaginaSinElDetalleDelOcr() {
        fakes.ocr(new com.docintel.processing.FakeOcrEngine()
                .byDefault(com.docintel.processing.OcrResult.unavailable("tesseract no encontrado")));
        byte[] pdf = invoiceWithScannedSecondPage();

        MvcTestResult spanish = sendIn(pdf, "factura.pdf", null);
        MvcTestResult english = sendIn(pdf, "factura.pdf", "en");

        assertThat(json(spanish).at("/processing/warnings")).isEqualTo(MAPPER.readTree(
                "[{\"code\": \"OCR_UNAVAILABLE\", \"page\": 2, \"message\": \"OCR no disponible en la página 2.\"}]"));
        assertThat(json(english).at("/processing/warnings")).isEqualTo(MAPPER.readTree(
                "[{\"code\": \"OCR_UNAVAILABLE\", \"page\": 2, \"message\": \"OCR is not available on page 2.\"}]"));
        assertThat(body(spanish)).doesNotContain("tesseract no encontrado");
        assertThat(body(english)).doesNotContain("tesseract no encontrado");
    }

    // Spec: document-api / Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta / Scenario: Detalle del OCR solo en el log
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void detalleDelOcrSoloEnElLog(CapturedOutput output) {
        fakes.ocr(new com.docintel.processing.FakeOcrEngine()
                .byDefault(com.docintel.processing.OcrResult.unavailable("tesseract no encontrado")));

        MvcTestResult result = sendIn(invoiceWithScannedSecondPage(), "factura-cliente-secreto.pdf", "en");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(result)).doesNotContain("tesseract no encontrado");
        assertThat(output.getAll()).contains("tesseract no encontrado", "OCR_UNAVAILABLE")
                .doesNotContain("factura-cliente-secreto");
    }

    // --- Contenido que no se traduce y registro en un único idioma ---

    /** Quita {@code processing.durationMillis} y la clave {@code message} de hallazgos y avisos. */
    private static ObjectNode withoutMessages(MvcTestResult result) {
        ObjectNode body = (ObjectNode) json(result);
        ((ObjectNode) body.get("processing")).remove("durationMillis");
        body.at("/validation/findings").forEach(finding -> ((ObjectNode) finding).remove("message"));
        body.at("/review/validation/findings").forEach(finding -> ((ObjectNode) finding).remove("message"));
        body.at("/processing/warnings").forEach(warning -> ((ObjectNode) warning).remove("message"));
        return body;
    }

    // Spec: document-api / Requirement: Contenido que no se traduce / Scenario: Mismo cuerpo salvo los mensajes
    @Test
    void mismoCuerpoSalvoLosMensajes() throws Exception {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));
        byte[] pdf = invoiceWithScannedSecondPage();

        MvcTestResult spanish = sendIn(pdf, "factura.pdf", null);
        MvcTestResult english = sendIn(pdf, "factura.pdf", "en");

        assertThat(json(english).at("/processing/warnings/0/code").stringValue()).isEqualTo("OCR_UNAVAILABLE");
        JSONAssert.assertEquals(MAPPER.writeValueAsString(withoutMessages(spanish)),
                MAPPER.writeValueAsString(withoutMessages(english)), JSONCompareMode.STRICT);
        JsonNode body = json(english);
        assertThat(body.at("/classification/reason").stringValue()).isEqualTo("Contiene 'FACTURA Nº F-2026/001'");
        assertThat(body.at("/validation/findings/0/code").stringValue()).isEqualTo("TOTAL_INCOHERENTE");
        assertThat(body.at("/validation/findings/0/path").stringValue()).isEqualTo("total");
        assertThat(body.at("/extraction/fields/total"))
                .isEqualTo(MAPPER.readTree("{\"value\": \"180.00\", \"page\": 1, \"quote\": \"TOTAL 181,50\"}"));
    }

    // Spec: document-api / Requirement: Contenido que no se traduce / Scenario: Motivo de un documento no soportado
    @Test
    void motivoDeUnDocumentoNoSoportado() {
        String reason = "Contrato de arrendamiento, no es factura ni albarán";
        fakes.classifier(FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED), reason));

        MvcTestResult result = sendIn(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), "contrato.pdf", "en");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode body = json(result);
        assertThat(body.get("status").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("outcome").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("classification")).isEqualTo(MAPPER.readTree(
                "{\"candidates\": [\"UNSUPPORTED\"], \"reason\": \"" + reason + "\"}"));
    }

    // Spec: document-api / Requirement: Registro en un único idioma / Scenario: Documento procesado pedido en inglés
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void documentoProcesadoPedidoEnIngles(CapturedOutput output) {
        MvcTestResult result = sendInvoiceIn("en");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(output.getAll()).contains("Documento procesado: resultado=EXTRACTED, estado=VALID");
    }

    // --- Documentos guardados: subida duplicada y consulta (add-persistence-docker) ---

    private static final String UNKNOWN_ID = "3f2b8c1e-0000-4000-8000-000000000000";

    private static String location(MvcTestResult result) {
        return result.getResponse().getHeader("Location");
    }

    private MvcTestResult getIn(String path, String acceptLanguage) {
        var request = mvc.get().uri(path);
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return request.exchange();
    }

    // Spec: document-api / Requirement: Endpoint de procesamiento de documentos / Scenario: Factura válida
    @Test
    void facturaValidaConIdYLocation() {
        MvcTestResult result = sendInvoice();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String id = json(result).get("id").stringValue();
        assertThat(java.util.UUID.fromString(id).toString()).isEqualTo(id);
        assertThat(location(result)).isEqualTo("/api/documents/" + id);
        assertThat(json(result).propertyNames().iterator().next()).isEqualTo("id");
    }

    // Spec: document-api / Requirement: Cabeceras de idioma / Scenario: Respuesta 200 en inglés
    @Test
    void respuesta200EnInglesDeUnDuplicado() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        assertThat(sendIn(pdf, "factura.pdf", null).getResponse().getStatus()).isEqualTo(201);

        MvcTestResult result = sendIn(pdf, "factura.pdf", "en-US,en;q=0.9");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("en");
        assertThat(result.getResponse().getHeaders("Vary")).contains("Accept-Language");
    }

    // Spec: document-api / Requirement: Subida de un documento ya guardado / Scenario: La misma factura con otro nombre
    @Test
    void laMismaFacturaConOtroNombre() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        MvcTestResult first = send(pdf, "factura.pdf");
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        String id = json(first).get("id").stringValue();

        MvcTestResult result = send(pdf, "copia.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeaderNames()).doesNotContain("Location");
        assertThat(json(result).get("id").stringValue()).isEqualTo(id);
        assertThat(json(result).at("/processing/fileName").stringValue()).isEqualTo("factura.pdf");
        assertThat(fakes.classifier().invocationCount()).isEqualTo(1);
        assertThat(fakes.extractor().invocationCount()).isEqualTo(1);
    }

    // Spec: document-api / Requirement: Subida de un documento ya guardado / Scenario: Duplicado pedido en otro idioma
    @Test
    void duplicadoPedidoEnOtroIdioma() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));
        byte[] pdf = PipelineFixtures.invoicePdf();
        assertThat(sendIn(pdf, "factura.pdf", null).getResponse().getStatus()).isEqualTo(201);

        MvcTestResult result = sendIn(pdf, "factura.pdf", "en");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("en");
        assertThat(findingAt(json(result), "TOTAL_INCOHERENTE", "total").get("message").stringValue())
                .isEqualTo("The total (180.00) does not match base + VAT − withholding (181.50).");
    }

    // Spec: document-api / Requirement: Consulta de un documento guardado / Scenario: Consulta tras la subida
    @Test
    void consultaTrasLaSubida() throws Exception {
        MvcTestResult created = sendInvoice();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);

        MvcTestResult result = getIn(location(created), null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_JSON);
        JSONAssert.assertEquals(body(created), body(result), JSONCompareMode.STRICT);
        assertThat(body(result)).doesNotContain("Concepto");
        assertThat(fakes.classifier().invocationCount()).isEqualTo(1);
        assertThat(fakes.extractor().invocationCount()).isEqualTo(1);
    }

    // Spec: document-api / Requirement: Consulta de un documento guardado / Scenario: Consulta en otro idioma
    @Test
    void consultaEnOtroIdioma() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));
        MvcTestResult created = sendIn(invoiceWithScannedSecondPage(), "factura.pdf", null);
        String id = json(created).get("id").stringValue();

        MvcTestResult result = getIn("/api/documents/" + id, "en");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("en");
        assertThat(findingAt(json(result), "TOTAL_INCOHERENTE", "total").get("message").stringValue())
                .isEqualTo("The total (180.00) does not match base + VAT − withholding (181.50).");
        assertThat(json(result).at("/processing/warnings")).isEqualTo(MAPPER.readTree(
                "[{\"code\": \"OCR_UNAVAILABLE\", \"page\": 2, \"message\": \"OCR is not available on page 2.\"}]"));
    }

    // Spec: document-api / Requirement: Cabeceras de idioma / Scenario: Consulta en inglés
    @Test
    void consultaEnIngles() {
        MvcTestResult created = sendInvoice();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);

        MvcTestResult result = getIn(location(created), "en-US,en;q=0.9");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("en");
        assertThat(result.getResponse().getHeaders("Vary")).contains("Accept-Language");
    }

    // Spec: document-api / Requirement: Documento no encontrado / Scenario: Id inexistente
    @Test
    void idInexistente() {
        MvcTestResult result = getIn("/api/documents/" + UNKNOWN_ID, null);

        JsonNode problem = assertSpanishProblem(result, 404, "document-not-found", "/api/documents/" + UNKNOWN_ID);
        assertThat(problem.get("title").stringValue()).isEqualTo("Documento no encontrado");
        assertThat(problem.get("detail").stringValue()).isEqualTo("No existe ningún documento con ese identificador.");
        assertThat(new TreeSet<>(problem.propertyNames()))
                .containsExactlyInAnyOrder("type", "title", "status", "detail", "instance");
    }

    // Spec: document-api / Requirement: Documento no encontrado / Scenario: Id que no es un UUID
    @Test
    void idQueNoEsUnUuid() {
        for (String path : List.of("/api/documents/abc", "/api/documents/123")) {
            MvcTestResult result = getIn(path, null);

            assertThat(result.getResponse().getStatus()).as(path).isEqualTo(404);
            JsonNode problem = json(result);
            assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:document-not-found");
            assertThat(problem.get("instance").stringValue()).isEqualTo(path);
            assertThat(body(result)).doesNotContain("Exception", "UUID");
        }
    }

    // Spec: document-api / Requirement: Documento no encontrado / Scenario: Id inexistente en inglés
    @Test
    void idInexistenteEnIngles() {
        MvcTestResult result = getIn("/api/documents/" + UNKNOWN_ID, "en");

        JsonNode problem = assertProblemEn(result, 404, "document-not-found", "/api/documents/" + UNKNOWN_ID);
        assertThat(problem.get("title").stringValue()).isEqualTo("Document not found");
        assertThat(problem.get("detail").stringValue()).isEqualTo("There is no document with that identifier.");
        assertThat(result.getResponse().getHeader("Content-Language")).isEqualTo("en");
    }

    // Spec: document-api / Requirement: Métodos de las rutas de documentos / Scenario: Método no permitido en un documento
    @Test
    void metodoNoPermitidoEnUnDocumento() {
        String path = "/api/documents/" + UNKNOWN_ID;
        for (MvcTestResult result : List.of(mvc.post().uri(path).exchange(), mvc.delete().uri(path).exchange())) {
            JsonNode problem = assertSpanishProblem(result, 405, "method-not-allowed", path);
            assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:method-not-allowed");
            assertThat(result.getResponse().getHeader("Allow")).isEqualTo("GET");
        }
    }

    // Spec: document-api / Requirement: Métodos de las rutas de documentos / Scenario: Formato no admitido en la consulta
    @Test
    void formatoNoAdmitidoEnLaConsulta() {
        MvcTestResult created = sendInvoice();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);

        MvcTestResult result = mvc.get().uri(location(created)).accept(MediaType.APPLICATION_XML).exchange();

        assertSpanishProblem(result, 406, "not-acceptable", location(created));
    }

    // Spec: document-api / Requirement: Métodos de las rutas de documentos / Scenario: Métodos de la colección
    @Test
    void metodosDeLaColeccion() {
        MvcTestResult put = mvc.put().uri(URI_PATH).exchange();
        MvcTestResult get = getIn(URI_PATH, null);

        assertSpanishProblem(put, 405, "method-not-allowed", URI_PATH);
        assertThat(allowedMethods(put)).containsExactlyInAnyOrder("GET", "POST");
        assertThat(get.getResponse().getStatus()).isEqualTo(200);
    }

    // --- Campo review (add-human-review) ---

    // Spec: document-review / Requirement: Estado inicial de la revisión / Scenario: Estado inicial de cada resultado
    @Test
    void estadoInicialDeCadaResultado() {
        JsonNode valid = json(sendInvoice());
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");
        fakes.extractor(new FakeDocumentExtractor(raw));
        // Otro PDF con el mismo texto y una línea más: con los mismos bytes sería un duplicado.
        JsonNode doubtful = json(send(TestPdfs.nativeText(
                PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001) + "\nCopia"), "dudosa.pdf"));
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.UNSUPPORTED));
        JsonNode contract = json(send(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), "contrato.pdf"));
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE));
        JsonNode ambiguous = json(send(TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77"), "dudoso.pdf"));
        JsonNode blank = json(send(TestPdfs.blank(2), "blanco.pdf"));

        List<JsonNode> bodies = List.of(valid, doubtful, contract, ambiguous, blank);
        assertThat(bodies).extracting(body -> body.at("/review/status").stringValue())
                .containsExactly("NOT_REQUIRED", "PENDING", "NOT_REQUIRED", "PENDING", "PENDING");
        assertThat(bodies).allSatisfy(body -> {
            assertThat(body.at("/review/version").intValue()).isZero();
            assertThat(body.at("/review/history")).isEqualTo(MAPPER.readTree("[]"));
        });
    }

    // Spec: document-api / Requirement: Revisión en la respuesta de un documento / Scenario: Documento sin revisar
    @Test
    void documentoSinRevisar() {
        JsonNode body = json(sendInvoice());

        assertThat(List.copyOf(body.propertyNames()).getLast()).isEqualTo("review");
        JsonNode review = body.get("review");
        assertThat(review.propertyNames()).containsExactly("status", "version", "correctedPaths", "extraction",
                "validation", "history");
        assertThat(review.get("status").stringValue()).isEqualTo("NOT_REQUIRED");
        assertThat(review.get("version").intValue()).isZero();
        assertThat(review.get("correctedPaths")).isEqualTo(MAPPER.readTree("[]"));
        assertThat(review.get("extraction").isObject()).isTrue();
        assertThat(review.get("extraction")).isEqualTo(body.get("extraction"));
        assertThat(review.get("validation").isObject()).isTrue();
        assertThat(review.get("validation")).isEqualTo(body.get("validation"));
        assertThat(review.get("history")).isEqualTo(MAPPER.readTree("[]"));
    }

    // Spec: document-api / Requirement: Revisión en la respuesta de un documento / Scenario: Documento sin extracción
    @Test
    void documentoSinExtraccion() {
        JsonNode body = json(send(TestPdfs.blank(2), "blanco.pdf"));

        assertThat(body.get("review")).isEqualTo(MAPPER.readTree("{\"status\": \"PENDING\", \"version\": 0,"
                + " \"correctedPaths\": [], \"extraction\": null, \"validation\": null, \"history\": []}"));
    }
}
