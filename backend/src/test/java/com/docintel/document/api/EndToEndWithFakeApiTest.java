package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.adapter.claude.ClaudeResponses;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi.RecordedRequest;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
@ImportTestcontainers(PostgresTestcontainer.class)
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

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTables() {
        jdbc.execute("TRUNCATE document CASCADE");
    }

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

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String body = DocumentControllerTest.body(result);
        ObjectNode actual = (ObjectNode) DocumentControllerTest.MAPPER.readTree(body);
        String id = actual.get("id").stringValue();
        actual.remove("id");
        actual.remove("review");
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

        assertThat(jdbc.queryForList("SELECT status FROM document WHERE id = ?::uuid", String.class, id))
                .containsExactly("VALID");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM document", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT model FROM llm_call WHERE document_id = ?::uuid ORDER BY position",
                String.class, id)).containsExactly("claude-haiku-5-5", "claude-opus-5-5");

        // Spec: document-api / Requirement: Extremo a extremo con el servidor falso / Scenario: Segunda subida y consulta sin llamar al servidor falso
        MvcTestResult second = mvc.post().uri("/api/documents").multipart()
                .file(DocumentControllerTest.file(pdf, "factura.pdf")).exchange();
        MvcTestResult fetched = mvc.get().uri(result.getResponse().getHeader("Location")).exchange();

        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        assertThat(DocumentControllerTest.json(second).get("id").stringValue()).isEqualTo(id);
        assertThat(fetched.getResponse().getStatus()).isEqualTo(200);
        JSONAssert.assertEquals(body, DocumentControllerTest.body(fetched), JSONCompareMode.STRICT);
        assertThat(API.requests()).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM document", Integer.class)).isEqualTo(1);
    }

    private MvcTestResult review(String id, String action, String body) {
        return mvc.post().uri("/api/documents/" + id + "/review/" + action).contentType(MediaType.APPLICATION_JSON)
                .content(body).exchange();
    }

    // Spec: document-api / Requirement: Rutas de revisión / Scenario: Revisión completa sin llamar al LLM
    @Test
    void revisionCompletaSinLlamarAlLlm() {
        int requestsBefore = API.requests().size();
        API.enqueue(ClaudeResponses.classification().response(), ClaudeResponses.invoice().response());
        MvcTestResult created = mvc.post().uri("/api/documents").multipart()
                .file(DocumentControllerTest.file(PipelineFixtures.invoicePdf(), "factura.pdf")).exchange();
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String id = DocumentControllerTest.json(created).get("id").stringValue();

        MvcTestResult correction = review(id, "corrections", "{\"version\": 0, \"reviewer\": \"Ana López\","
                + " \"changes\": [{\"op\": \"SET\", \"path\": \"total\", \"value\": \"180.00\"}]}");
        MvcTestResult withoutReason = review(id, "approval", "{\"version\": 1, \"reviewer\": \"Ana López\"}");
        MvcTestResult approval = review(id, "approval", "{\"version\": 1, \"reviewer\": \"Ana López\","
                + " \"reason\": \"El papel está mal sumado\"}");

        assertThat(correction.getResponse().getStatus()).isEqualTo(200);
        assertThat(DocumentControllerTest.json(correction).at("/review/status").stringValue()).isEqualTo("PENDING");
        assertThat(withoutReason.getResponse().getStatus()).isEqualTo(422);
        assertThat(approval.getResponse().getStatus()).isEqualTo(200);
        assertThat(DocumentControllerTest.json(approval).at("/review/status").stringValue()).isEqualTo("APPROVED");
        assertThat(API.requests()).hasSize(requestsBefore + 2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM review_action", Integer.class)).isEqualTo(2);
    }
}
