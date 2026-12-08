package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import jakarta.servlet.MultipartConfigElement;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;

/** Contexto completo con {@code docintel.processing.max-file-size=1KB}, sin clave y sin llamadas al LLM. */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = {"docintel.processing.max-file-size=1KB", "docintel.extraction.claude.api-key="})
class MultipartThresholdSmallLimitTest {

    @Autowired
    private MultipartConfigElement multipart;

    // Spec: document-api / Requirement: Fichero demasiado grande
    @Test
    void umbralDeDiscoIgualAlTamanoMaximoConLimiteDe1Kb() {
        assertThat(multipart.getMaxFileSize()).isEqualTo(1024L);
        assertThat(multipart.getFileSizeThreshold()).isEqualTo(1024);
        assertThat(multipart.getMaxRequestSize()).isEqualTo(1024L + 1_048_576L);
    }
}
