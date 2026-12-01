package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Configuración de la clasificación sin Spring. */
class ClaudeClassificationPropertiesTest {

    static void assertDefaults(ClaudeClassificationProperties properties) {
        assertThat(properties.model()).isEqualTo("claude-haiku-5-5");
        assertThat(properties.maxTokens()).isEqualTo(2048);
        assertThat(properties.effort()).isEqualTo(ClaudeProperties.Effort.LOW);
        assertThat(properties.promptVersion()).isEqualTo("v1");
    }

    // Spec: claude-classification / Requirement: Configuración de la clasificación / Scenario: Valores por defecto sin Spring
    @Test
    void valoresPorDefectoSinSpring() {
        assertDefaults(ClaudeClassificationProperties.defaults());
    }

    static Stream<Named<Supplier<ClaudeClassificationProperties>>> invalidValues() {
        ClaudeClassificationProperties d = ClaudeClassificationProperties.defaults();
        return Stream.of(
                Named.of("max-tokens 1023",
                        () -> new ClaudeClassificationProperties(d.model(), 1023, d.effort(), d.promptVersion())),
                Named.of("max-tokens 32001",
                        () -> new ClaudeClassificationProperties(d.model(), 32001, d.effort(), d.promptVersion())),
                Named.of("effort disabled", () -> new ClaudeClassificationProperties(d.model(), d.maxTokens(),
                        ClaudeProperties.Effort.of("disabled"), d.promptVersion())),
                Named.of("effort null",
                        () -> new ClaudeClassificationProperties(d.model(), d.maxTokens(), null, d.promptVersion())),
                Named.of("model 'Claude Haiku'", () -> new ClaudeClassificationProperties(
                        "Claude Haiku", d.maxTokens(), d.effort(), d.promptVersion())),
                Named.of("prompt-version v0",
                        () -> new ClaudeClassificationProperties(d.model(), d.maxTokens(), d.effort(), "v0")));
    }

    // Spec: claude-classification / Requirement: Configuración de la clasificación / Scenario: Valores de clasificación no válidos
    @ParameterizedTest
    @MethodSource("invalidValues")
    void valoresDeClasificacionNoValidos(Supplier<ClaudeClassificationProperties> construction) {
        assertThatThrownBy(construction::get).isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: claude-classification / Requirement: Configuración de la clasificación
    @Test
    void limitesValidosConservados() {
        assertThat(new ClaudeClassificationProperties("claude-opus-5-5", 1024, ClaudeProperties.Effort.HIGH, "v2"))
                .isEqualTo(new ClaudeClassificationProperties(
                        "claude-opus-5-5", 1024, ClaudeProperties.Effort.HIGH, "v2"));
        assertThat(new ClaudeClassificationProperties("claude-haiku-5-5", 32000, ClaudeProperties.Effort.MEDIUM,
                "v1").maxTokens()).isEqualTo(32000);
    }
}
