package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import jakarta.servlet.MultipartConfigElement;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

/** Contexto completo con la configuración por defecto, sin clave y sin llamadas al LLM. */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = "docintel.extraction.claude.api-key=")
class MultipartLimitsTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private Environment environment;

    // Spec: document-api / Requirement: Fichero demasiado grande / Scenario: Límites por defecto alineados
    @Test
    void limitesPorDefectoAlineados() {
        assertThat(context.getBeansOfType(MultipartConfigElement.class)).hasSize(1);
        MultipartConfigElement multipart = context.getBean(MultipartConfigElement.class);

        assertThat(multipart.getMaxFileSize()).isEqualTo(10_485_760L);
        assertThat(multipart.getMaxRequestSize()).isEqualTo(11_534_336L);
        assertThat(multipart.getFileSizeThreshold()).isEqualTo(10_485_760);
    }

    // Spec: document-api / Requirement: Demo local protegida / Scenario: Solo en local
    @Test
    void soloEnLocal() {
        assertThat(System.getenv("SERVER_ADDRESS")).as("el test exige que SERVER_ADDRESS no esté definida").isNull();

        assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
    }
}
