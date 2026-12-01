package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.PipelineFixtures;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/** Contexto completo sin clave y con el adaptador apuntando al servidor HTTP falso: no sale ninguna petición. */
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
}
