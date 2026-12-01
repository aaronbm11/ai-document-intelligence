package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.adapter.claude.ClaudeResponses;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi.RecordedRequest;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Contexto completo de Spring con el adaptador de Claude apuntando al servidor HTTP falso y respuestas grabadas: una
 * petición de clasificación seguida de una de extracción. Ningún test llama a la API real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class EndToEndWithFakeApiTest {

    private static final FakeAnthropicApi API = new FakeAnthropicApi();

    @DynamicPropertySource
    static void claude(DynamicPropertyRegistry registry) {
        registry.add("docintel.extraction.claude.api-key", () -> "sk-ant-test-0000");
        registry.add("docintel.extraction.claude.max-retries", () -> "0");
        registry.add("docintel.extraction.claude.base-url", API::baseUrl);
    }

    @AfterAll
    static void closeApi() {
        API.close();
    }

    @Autowired
    private MockMvcTester mvc;

    private static String system(RecordedRequest request) {
        JsonNode system = request.json().get("system");
        return system.isString() ? system.stringValue() : system.get(0).get("text").stringValue();
    }

    // Spec: document-api / Requirement: Extremo a extremo con el servidor falso / Scenario: Factura de principio a fin
    @Test
    void facturaDePrincipioAFin(CapturedOutput output) throws Exception {
        API.enqueue(ClaudeResponses.classification().response(), ClaudeResponses.invoice().response());
        byte[] pdf = PipelineFixtures.invoicePdf();

        MvcTestResult result = mvc.post().uri("/api/documents").multipart()
                .file(DocumentControllerTest.file(pdf, "factura.pdf")).exchange();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String body = DocumentControllerTest.body(result);
        ObjectNode actual = (ObjectNode) DocumentControllerTest.MAPPER.readTree(body);
        ObjectNode expected = (ObjectNode) DocumentControllerTest.MAPPER.readTree(
                TestResources.read("document-api/invoice-f-2026-001.response.json"));
        assertThat(actual.at("/processing/sizeBytes").longValue()).isEqualTo(pdf.length);
        for (String pointer : List.of("/processing/durationMillis", "/llm/calls/0/latencyMillis",
                "/llm/calls/1/latencyMillis", "/llm/totalLatencyMillis")) {
            assertThat(actual.at(pointer).isIntegralNumber()).as(pointer).isTrue();
            assertThat(actual.at(pointer).longValue()).as(pointer).isNotNegative();
        }
        ((ObjectNode) actual.get("processing")).set("sizeBytes", expected.at("/processing/sizeBytes"));
        ((ObjectNode) actual.get("processing")).set("durationMillis", expected.at("/processing/durationMillis"));
        ((ObjectNode) actual.at("/llm/calls/0")).set("latencyMillis", expected.at("/llm/calls/0/latencyMillis"));
        ((ObjectNode) actual.at("/llm/calls/1")).set("latencyMillis", expected.at("/llm/calls/1/latencyMillis"));
        ((ObjectNode) actual.get("llm")).set("totalLatencyMillis", expected.at("/llm/totalLatencyMillis"));
        JSONAssert.assertEquals(DocumentControllerTest.MAPPER.writeValueAsString(expected),
                DocumentControllerTest.MAPPER.writeValueAsString(actual), JSONCompareMode.STRICT);

        List<RecordedRequest> requests = API.requests();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).json().get("model").stringValue()).isEqualTo("claude-haiku-5-5");
        assertThat(system(requests.get(0))).isEqualTo(TestResources.read("prompts/classification/v1.md"));
        assertThat(requests.get(1).json().get("model").stringValue()).isEqualTo("claude-opus-5-5");
        assertThat(system(requests.get(1))).isEqualTo(TestResources.read("prompts/invoice/v1.md"));

        assertThat(body).doesNotContain("sk-ant-test-0000", "Concepto");
        assertThat(output.getAll()).doesNotContain("sk-ant-test-0000", "Concepto", "F-2026/001");
    }
}
