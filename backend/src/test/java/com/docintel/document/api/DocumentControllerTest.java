package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TestPdfs;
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
        DocumentPipeline documentPipeline(PipelineFakes fakes, ProcessingProperties processing) {
            return fakes.pipeline(processing);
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

    private static ExtractionFailedException failure(ExtractionFailureReason reason, String message) {
        return new ExtractionFailedException(reason, message, null);
    }

    // Spec: document-api / Requirement: Endpoint de procesamiento de documentos / Scenario: Factura válida
    @Test
    void facturaValida() throws Exception {
        byte[] pdf = PipelineFixtures.invoicePdf();

        MvcTestResult result = send(pdf, "factura.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()))
                .isEqualTo(MediaType.APPLICATION_JSON);
        ObjectNode actual = (ObjectNode) json(result);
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

    // Spec: document-api / Requirement: Estados de negocio con 200 / Scenario: Contrato no soportado
    @Test
    void contratoNoSoportado() {
        String reason = "Contrato de arrendamiento, no es factura ni albarán";
        fakes.classifier(FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED), reason));

        MvcTestResult result = send(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"), "contrato.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = json(result);
        assertThat(body.get("status").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("outcome").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("documentType").stringValue()).isEqualTo("UNSUPPORTED");
        assertThat(body.get("classification")).isEqualTo(MAPPER.readTree(
                "{\"candidates\": [\"UNSUPPORTED\"], \"reason\": \"" + reason + "\"}"));
        assertThat(body.get("extraction").isNull()).isTrue();
        assertThat(body.get("validation").isNull()).isTrue();
    }

    // Spec: document-api / Requirement: Estados de negocio con 200 / Scenario: Documento ambiguo
    @Test
    void documentoAmbiguo() {
        fakes.classifier(FakeDocumentClassifier.returning(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE));

        MvcTestResult result = send(TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77"), "dudoso.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = json(result);
        assertThat(body.get("status").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(body.get("outcome").stringValue()).isEqualTo("AMBIGUOUS");
        assertThat(body.get("documentType").isNull()).isTrue();
        assertThat(body.at("/classification/candidates")).isEqualTo(MAPPER.readTree("[\"INVOICE\", \"DELIVERY_NOTE\"]"));
        assertThat(body.get("extraction").isNull()).isTrue();
        assertThat(body.get("validation").isNull()).isTrue();
    }

    // Spec: document-api / Requirement: Estados de negocio con 200 / Scenario: Documento sin texto
    @Test
    void documentoSinTexto() {
        MvcTestResult result = send(TestPdfs.blank(2), "blanco.pdf");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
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
                            addMessage("problem." + slug + ".title", DocumentApiExceptionHandler.LOCALE,
                                    texts.title());
                            addMessage("problem." + slug + ".detail", DocumentApiExceptionHandler.LOCALE,
                                    texts.detail());
                        });
                    }
                });
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest("POST", URI_PATH);

        var response = handler.handleMultipart(
                new org.springframework.web.multipart.MultipartException("boundary roto"),
                new org.springframework.web.context.request.ServletWebRequest(request));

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
}
