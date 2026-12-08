package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/** Contexto completo sin clave y con el adaptador apuntando al servidor HTTP falso: no sale ninguna petición. */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = "docintel.extraction.claude.api-key=")
@AutoConfigureMockMvc
class NoApiKeyTest {

    private static final FakeAnthropicApi API = new FakeAnthropicApi();

    @DynamicPropertySource
    static void claude(DynamicPropertyRegistry registry) {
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

    // Spec: document-api / Requirement: Demo local protegida / Scenario: Sin clave no se llama al proveedor
    @Test
    void sinClaveNoSeLlamaAlProveedor() {
        MvcTestResult result = mvc.post().uri("/api/documents").multipart()
                .file(DocumentControllerTest.file(PipelineFixtures.invoicePdf(), "factura.pdf")).exchange();

        JsonNode problem = DocumentControllerTest.assertProblem(result, 503, "llm-not-configured");
        assertThat(problem.get("stage").stringValue()).isEqualTo("CLASSIFICATION");
        assertThat(problem.get("retryable").booleanValue()).isFalse();
        assertThat(API.requestCount()).isZero();
    }

    // Spec: document-persistence / Requirement: Rechazos y fallos sin guardar / Scenario: Sin clave no se guarda nada
    @Test
    void sinClaveNoSeGuardaNada() {
        MvcTestResult result = mvc.post().uri("/api/documents").multipart()
                .file(DocumentControllerTest.file(PipelineFixtures.invoicePdf(), "factura.pdf")).exchange();

        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(DocumentControllerTest.json(result).get("type").stringValue())
                .isEqualTo("urn:docintel:problem:llm-not-configured");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM document", Integer.class)).isZero();
    }
}
