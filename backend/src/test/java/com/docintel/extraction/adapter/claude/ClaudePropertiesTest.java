package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.adapter.claude.ClaudeProperties.Effort;
import com.docintel.extraction.adapter.claude.ClaudeProperties.ModelPrice;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ClaudePropertiesTest {

    /** Comprueba los valores del escenario «Valores por defecto» (lo reutiliza el test con Spring). */
    static void assertDefaults(ClaudeProperties properties) {
        assertThat(properties.baseUrl()).isEqualTo("https://api.anthropic.com");
        assertThat(properties.model()).isEqualTo("claude-opus-5-5");
        assertThat(properties.maxTokens()).isEqualTo(16_000);
        assertThat(properties.effort()).isEqualTo(Effort.LOW);
        assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(300));
        assertThat(properties.maxRetries()).isEqualTo(2);
        assertThat(properties.invoicePromptVersion()).isEqualTo("v1");
        assertThat(properties.deliveryNotePromptVersion()).isEqualTo("v1");
        assertThat(properties.hasApiKey()).isFalse();
        assertPrice(properties, "claude-opus-5-5", "4", "20");
        assertPrice(properties, "claude-sonnet-5-5", "2", "10");
        assertPrice(properties, "claude-haiku-5-5", "0.10", "0.50");
    }

    static void assertPrice(ClaudeProperties properties, String model, String input, String output) {
        ModelPrice price = properties.pricing().get(model);
        assertThat(price).as("precio de " + model).isNotNull();
        assertThat(price.inputPerMtok()).isEqualByComparingTo(input);
        assertThat(price.outputPerMtok()).isEqualByComparingTo(output);
    }

    // Spec: claude-extraction / Requirement: Configuración del adaptador / Scenario: Valores por defecto sin Spring
    @Test
    void valoresPorDefectoSinSpring() {
        ClaudeProperties defaults = ClaudeProperties.defaults();

        assertDefaults(defaults);
        assertThat(defaults.apiKey()).isNull();
        assertThat(defaults.pricing()).hasSize(3);
    }

    static Stream<Arguments> validLimits() {
        return Stream.of(
                valid("max-tokens 1024", p -> p.maxTokens(1024), ClaudeProperties::maxTokens, 1024),
                valid("max-tokens 32000", p -> p.maxTokens(32_000), ClaudeProperties::maxTokens, 32_000),
                valid("timeout 1ms", p -> p.timeout(Duration.ofMillis(1)), ClaudeProperties::timeout,
                        Duration.ofMillis(1)),
                valid("timeout 600s", p -> p.timeout(Duration.ofSeconds(600)), ClaudeProperties::timeout,
                        Duration.ofSeconds(600)),
                valid("max-retries 0", p -> p.maxRetries(0), ClaudeProperties::maxRetries, 0),
                valid("max-retries 5", p -> p.maxRetries(5), ClaudeProperties::maxRetries, 5),
                valid("effort high", p -> p.effort(Effort.of("high")), ClaudeProperties::effort, Effort.HIGH),
                valid("base-url http://127.0.0.1:8089", p -> p.baseUrl("http://127.0.0.1:8089"),
                        ClaudeProperties::baseUrl, "http://127.0.0.1:8089"),
                valid("model claude-sonnet-5-5", p -> p.model("claude-sonnet-5-5"), ClaudeProperties::model,
                        "claude-sonnet-5-5"),
                valid("prompt-version.invoice v12", p -> p.invoicePromptVersion("v12"),
                        ClaudeProperties::invoicePromptVersion, "v12"),
                valid("precios 0 y 0", p -> p.price("claude-gratis-1", new ModelPrice(BigDecimal.ZERO, BigDecimal.ZERO)),
                        properties -> properties.pricing().get("claude-gratis-1"),
                        new ModelPrice(BigDecimal.ZERO, BigDecimal.ZERO)));
    }

    private static Arguments valid(String name, Function<TestClaudeProperties, TestClaudeProperties> change,
            Function<ClaudeProperties, Object> read, Object expected) {
        return Arguments.of(Named.of(name, change), read, expected);
    }

    // Spec: claude-extraction / Requirement: Límites de la configuración / Scenario: Valores límite válidos
    @ParameterizedTest
    @MethodSource("validLimits")
    void valoresLimiteValidos(Function<TestClaudeProperties, TestClaudeProperties> change,
            Function<ClaudeProperties, Object> read, Object expected) {
        ClaudeProperties properties = change.apply(TestClaudeProperties.defaults()).build();

        assertThat(read.apply(properties)).isEqualTo(expected);
    }

    static Stream<Arguments> invalidValues() {
        return Stream.of(
                invalid("max-tokens 1023", p -> p.maxTokens(1023)),
                invalid("max-tokens 32001", p -> p.maxTokens(32_001)),
                invalid("effort disabled", p -> p.effort(Effort.of("disabled"))),
                invalid("effort vacío", p -> p.effort(Effort.of(""))),
                invalid("effort nulo", p -> p.effort(null)),
                invalid("effort LOW", p -> p.effort(Effort.of("LOW"))),
                invalid("effort con espacios", p -> p.effort(Effort.of(" low "))),
                invalid("timeout 0s", p -> p.timeout(Duration.ZERO)),
                invalid("timeout -1s", p -> p.timeout(Duration.ofSeconds(-1))),
                invalid("timeout 601s", p -> p.timeout(Duration.ofSeconds(601))),
                invalid("max-retries -1", p -> p.maxRetries(-1)),
                invalid("max-retries 6", p -> p.maxRetries(6)),
                invalid("model en blanco", p -> p.model("   ")),
                invalid("model Claude Opus", p -> p.model("Claude Opus")),
                invalid("base-url ftp", p -> p.baseUrl("ftp://api.anthropic.com")),
                invalid("base-url relativa", p -> p.baseUrl("api.anthropic.com")),
                invalid("base-url con credenciales", p -> p.baseUrl("https://user:pw@api.anthropic.com")),
                invalid("prompt-version.invoice 1", p -> p.invoicePromptVersion("1")),
                invalid("prompt-version.invoice v0", p -> p.invoicePromptVersion("v0")),
                invalid("prompt-version.invoice ../v1", p -> p.invoicePromptVersion("../v1")),
                invalid("prompt-version.delivery-note ../v1", p -> p.deliveryNotePromptVersion("../v1")),
                invalid("precio de entrada -0.01",
                        p -> p.price("claude-opus-5-5", new ModelPrice(new BigDecimal("-0.01"), BigDecimal.TEN))),
                invalid("modelo con entrada y sin salida",
                        p -> p.price("claude-nuevo-6", new ModelPrice(new BigDecimal("3"), null))));
    }

    private static Arguments invalid(String name, Function<TestClaudeProperties, TestClaudeProperties> change) {
        return Arguments.of(Named.of(name, change));
    }

    // Spec: claude-extraction / Requirement: Límites de la configuración / Scenario: Valores no válidos
    @ParameterizedTest
    @MethodSource("invalidValues")
    void valoresNoValidos(Function<TestClaudeProperties, TestClaudeProperties> change) {
        assertThatThrownBy(() -> change.apply(TestClaudeProperties.defaults()).build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: claude-extraction / Requirement: Límites de la configuración / Scenario: Valores no válidos
    @ParameterizedTest
    @ValueSource(strings = {
        "https://user:pw@api.anthropic.com", "ftp://user:pw@host", "https://user:pw@api anthropic.com/^"})
    void laUriConCredencialesNoApareceEnElMensaje(String baseUrl) {
        assertThatThrownBy(() -> TestClaudeProperties.defaults().baseUrl(baseUrl).build())
                .isInstanceOf(IllegalArgumentException.class)
                .message().doesNotContain("pw").doesNotContain("user");
    }

    // Spec: claude-extraction / Requirement: Clave API
    @ParameterizedTest
    @ValueSource(strings = {"sk-ant-test-0000\r", "sk-ant-test-0000\n", "sk-ant test-0000", "sk-ant-tést-0000"})
    void claveConCaracteresNoVisiblesRechazadaSinMostrarla(String apiKey) {
        assertThatThrownBy(() -> TestClaudeProperties.defaults().apiKey(apiKey).build())
                .isInstanceOf(IllegalArgumentException.class)
                .message().doesNotContain("sk-ant");
    }

    // Spec: claude-extraction / Requirement: Clave API
    @Test
    void claveAsciiVisibleOEnBlancoAdmitida() {
        assertThat(TestClaudeProperties.defaults().apiKey("sk-ant-test-0000").build().hasApiKey()).isTrue();
        assertThat(TestClaudeProperties.defaults().apiKey("  ").build().hasApiKey()).isFalse();
        assertThat(TestClaudeProperties.defaults().apiKey(null).build().hasApiKey()).isFalse();
    }

    // Spec: claude-extraction / Requirement: Clave API / Scenario: Clave fuera de toString
    @Test
    void claveFueraDeToString() {
        ClaudeProperties withKey = TestClaudeProperties.defaults().apiKey("sk-ant-test-0000").build();
        ClaudeProperties withoutKey = TestClaudeProperties.defaults().build();

        assertThat(withKey.toString()).doesNotContain("sk-ant-test-0000").contains("apiKey=***");
        assertThat(withoutKey.toString()).contains("apiKey=<ausente>");
    }

    @Test
    void losPreciosSonInmutables() {
        ClaudeProperties properties = ClaudeProperties.defaults();

        assertThatThrownBy(() -> properties.pricing().put("x", new ModelPrice(BigDecimal.ONE, BigDecimal.ONE)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(Map.copyOf(properties.pricing())).containsKey("claude-opus-5-5");
    }
}
