package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import com.docintel.extraction.DocumentExtractor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;

/**
 * La aplicación completa, con su {@code application.properties}, lee la clave de {@code ANTHROPIC_API_KEY} (aquí, una
 * propiedad equivalente a la variable de entorno). No se hace ninguna llamada a la API.
 */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = "ANTHROPIC_API_KEY=sk-ant-test-0000")
class ClaudeApiKeyFromEnvironmentTest {

    @Autowired
    private ClaudeProperties properties;

    @Autowired
    private DocumentExtractor extractor;

    // Spec: claude-extraction / Requirement: Clave API / Scenario: Clave desde la variable de entorno
    @Test
    void claveDesdeLaVariableDeEntorno() {
        assertThat(properties.apiKey()).isEqualTo("sk-ant-test-0000");
        assertThat(extractor).isInstanceOf(ClaudeDocumentExtractor.class);
    }
}
