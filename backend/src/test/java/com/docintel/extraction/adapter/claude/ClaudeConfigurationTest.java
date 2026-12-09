package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentExtractorFactory;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.adapter.claude.config.ClaudeConfiguration;
import com.docintel.extraction.adapter.claude.config.ClaudeConfigurationProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Configuración de Spring del adaptador de Claude ({@code docintel.extraction.claude.*}). */
class ClaudeConfigurationTest {

    private static final String PREFIX = "docintel.extraction.claude.";

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(ClaudeConfiguration.class);

    // Spec: claude-extraction / Requirement: Configuración del adaptador / Scenario: Valores por defecto
    @Test
    void valoresPorDefecto() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            ClaudePropertiesTest.assertDefaults(context.getBean(ClaudeProperties.class));
            assertThat(context.getBean(ClaudeProperties.class).pricing()).hasSize(3);
            assertThat(context).hasSingleBean(DocumentExtractor.class);
            assertThat(context.getBean(DocumentExtractor.class)).isInstanceOf(ClaudeDocumentExtractor.class);
        });
    }

    // Spec: claude-extraction / Requirement: Límites de la configuración / Scenario: Valor no válido con Spring
    @Test
    void valorNoValidoConSpring() {
        runner.withPropertyValues(PREFIX + "max-tokens=0").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().isInstanceOf(IllegalArgumentException.class);
        });
    }

    // Spec: claude-extraction / Requirement: Límites de la configuración
    @Test
    void effortNoValidoConSpring() {
        runner.withPropertyValues(PREFIX + "effort=disabled").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().isInstanceOf(IllegalArgumentException.class);
        });
    }

    // Spec: claude-extraction / Requirement: Precios configurados / Scenario: Valores sobrescritos
    @Test
    void valoresSobrescritos() {
        runner.withPropertyValues(
                        PREFIX + "model=claude-sonnet-5-5",
                        PREFIX + "effort=medium",
                        PREFIX + "timeout=60s",
                        PREFIX + "pricing[claude-opus-5-5].input-per-mtok=5")
                .run(context -> {
                    ClaudeProperties properties = context.getBean(ClaudeProperties.class);
                    assertThat(properties.model()).isEqualTo("claude-sonnet-5-5");
                    assertThat(properties.effort()).isEqualTo(ClaudeProperties.Effort.MEDIUM);
                    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(60));
                    ClaudePropertiesTest.assertPrice(properties, "claude-opus-5-5", "5", "20");
                    ClaudePropertiesTest.assertPrice(properties, "claude-sonnet-5-5", "2", "10");
                    ClaudePropertiesTest.assertPrice(properties, "claude-haiku-5-5", "0.10", "0.50");
                });
    }

    // Spec: claude-extraction / Requirement: Precios configurados / Scenario: Modelo nuevo con un solo precio
    @Test
    void modeloNuevoConUnSoloPrecio() {
        runner.withPropertyValues(PREFIX + "pricing[claude-nuevo-6].input-per-mtok=3").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().isInstanceOf(IllegalArgumentException.class);
        });
    }

    // Spec: claude-extraction / Requirement: Precios configurados / Scenario: Modelo nuevo con los dos precios
    @Test
    void modeloNuevoConLosDosPrecios() {
        runner.withPropertyValues(
                        PREFIX + "pricing[claude-nuevo-6].input-per-mtok=3",
                        PREFIX + "pricing[claude-nuevo-6].output-per-mtok=15")
                .run(context -> {
                    ClaudeProperties properties = context.getBean(ClaudeProperties.class);
                    ClaudePropertiesTest.assertPrice(properties, "claude-nuevo-6", "3", "15");
                    ClaudePropertiesTest.assertPrice(properties, "claude-opus-5-5", "4", "20");
                    ClaudePropertiesTest.assertPrice(properties, "claude-sonnet-5-5", "2", "10");
                    ClaudePropertiesTest.assertPrice(properties, "claude-haiku-5-5", "0.10", "0.50");
                    assertThat(properties.pricing()).hasSize(4);
                });
    }

    // Spec: claude-extraction / Requirement: Clave API / Scenario: Clave fuera de toString
    @Test
    void claveFueraDeToStringDeLasPropiedadesDeSpring() {
        runner.withPropertyValues(PREFIX + "api-key=sk-ant-test-0000").run(context -> {
            ClaudeConfigurationProperties configuration = context.getBean(ClaudeConfigurationProperties.class);
            assertThat(configuration.apiKey()).isEqualTo("sk-ant-test-0000");
            assertThat(configuration.toString()).doesNotContain("sk-ant-test-0000").contains("apiKey=***");
            assertThat(context.getBean(ClaudeProperties.class).toString())
                    .doesNotContain("sk-ant-test-0000").contains("apiKey=***");
        });
    }

    // Spec: processing-progress / Requirement: Modelo que va a trabajar / Scenario: Modelos configurados de Claude
    @Test
    void modeloConfiguradoSinClave() {
        runner.withPropertyValues(PREFIX + "api-key=").run(context -> assertThat(context.getBean(DocumentExtractor.class).model())
                .contains(new LlmModel("anthropic", "claude-opus-5-5")));
        runner.withPropertyValues(
                        PREFIX + "api-key=",
                        PREFIX + "model=claude-sonnet-5-5",
                        PREFIX + "classification.model=claude-opus-5-5")
                .run(context -> assertThat(context.getBean(DocumentExtractor.class).model())
                        .contains(new LlmModel("anthropic", "claude-sonnet-5-5")));
    }

    // Spec: claude-extraction / Requirement: Instancias y cierre de la fábrica de Claude / Scenario: Bean de la fábrica
    @Test
    void beanDeLaFabrica() {
        ClaudeDocumentExtractorFactory[] factory = new ClaudeDocumentExtractorFactory[1];
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(DocumentExtractorFactory.class);
            assertThat(context.getBean(DocumentExtractorFactory.class))
                    .isInstanceOf(ClaudeDocumentExtractorFactory.class);
            factory[0] = (ClaudeDocumentExtractorFactory) context.getBean(DocumentExtractorFactory.class);
            assertThat(factory[0].closed()).isFalse();
            assertThat(context.getBean(DocumentExtractor.class)).isInstanceOf(ClaudeDocumentExtractor.class);
            assertThat(context.getBean(DocumentExtractor.class).model())
                    .contains(new LlmModel("anthropic", "claude-opus-5-5"));
        });
        assertThat(factory[0].closed()).isTrue();
    }
}
