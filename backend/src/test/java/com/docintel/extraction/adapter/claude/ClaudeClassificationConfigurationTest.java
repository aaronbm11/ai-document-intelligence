package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.adapter.claude.config.ClaudeConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Configuración de Spring de la clasificación ({@code docintel.extraction.claude.classification.*}). */
class ClaudeClassificationConfigurationTest {

    private static final String PREFIX = "docintel.extraction.claude.";

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(ClaudeConfiguration.class);

    // Spec: claude-classification / Requirement: Configuración de la clasificación / Scenario: Valores por defecto de la clasificación
    @Test
    void valoresPorDefectoDeLaClasificacion() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            ClaudeClassificationPropertiesTest.assertDefaults(context.getBean(ClaudeClassificationProperties.class));
            assertThat(context).hasSingleBean(DocumentClassifier.class);
            assertThat(context.getBean(DocumentClassifier.class)).isInstanceOf(ClaudeDocumentClassifier.class);
            assertThat(context.getBean(ClaudeProperties.class).model()).isEqualTo("claude-opus-5-5");
        });
    }

    // Spec: claude-classification / Requirement: Configuración de la clasificación / Scenario: Configuración compartida
    @Test
    void configuracionCompartida() {
        runner.withPropertyValues(
                        PREFIX + "base-url=http://127.0.0.1:8089",
                        PREFIX + "max-retries=0",
                        PREFIX + "classification.model=claude-sonnet-5-5")
                .run(context -> {
                    ClaudeDocumentClassifier classifier =
                            (ClaudeDocumentClassifier) context.getBean(DocumentClassifier.class);
                    assertThat(classifier.properties().baseUrl()).isEqualTo("http://127.0.0.1:8089");
                    assertThat(classifier.properties().maxRetries()).isZero();
                    assertThat(classifier.classification().model()).isEqualTo("claude-sonnet-5-5");
                    assertThat(classifier.properties()).isSameAs(context.getBean(ClaudeProperties.class));
                    assertThat(context.getBean(ClaudeProperties.class).model()).isEqualTo("claude-opus-5-5");
                });
    }

    // Spec: claude-classification / Requirement: Configuración de la clasificación / Scenario: Valor de clasificación no válido con Spring
    @Test
    void valorDeClasificacionNoValidoConSpring() {
        runner.withPropertyValues(PREFIX + "classification.max-tokens=0").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().isInstanceOf(IllegalArgumentException.class);
        });
    }

    // Spec: claude-classification / Requirement: Configuración de la clasificación
    @Test
    void valoresDeClasificacionSobrescritos() {
        runner.withPropertyValues(
                        PREFIX + "classification.max-tokens=4096",
                        PREFIX + "classification.effort=medium",
                        PREFIX + "classification.prompt-version=v1")
                .run(context -> {
                    ClaudeClassificationProperties properties = context.getBean(ClaudeClassificationProperties.class);
                    assertThat(properties.maxTokens()).isEqualTo(4096);
                    assertThat(properties.effort()).isEqualTo(ClaudeProperties.Effort.MEDIUM);
                });
    }

    // Spec: processing-progress / Requirement: Modelo que va a trabajar / Scenario: Modelos configurados de Claude
    @Test
    void modeloConfiguradoSinClave() {
        runner.withPropertyValues(PREFIX + "api-key=").run(context -> assertThat(context.getBean(DocumentClassifier.class).model())
                .contains(new LlmModel("anthropic", "claude-haiku-5-5")));
        runner.withPropertyValues(
                        PREFIX + "api-key=",
                        PREFIX + "model=claude-sonnet-5-5",
                        PREFIX + "classification.model=claude-opus-5-5")
                .run(context -> assertThat(context.getBean(DocumentClassifier.class).model())
                        .contains(new LlmModel("anthropic", "claude-opus-5-5")));
    }
}
