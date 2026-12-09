package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Ajustes y precios de la fábrica de extractores. */
class ExtractorSettingsTest {

    static final String ZEROS = "0".repeat(64);

    private static List<String> components(Class<? extends Record> type) {
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).toList();
    }

    // Spec: extraction-schema / Requirement: Ajustes y precios de la fábrica / Scenario: Componentes de los records
    @Test
    void componentesDeLosRecords() {
        assertThat(components(ExtractorSettings.class)).containsExactly("provider", "configured", "effort",
                "maxTokens", "maxRetries", "timeout", "invoicePromptVersion", "deliveryNotePromptVersion",
                "promptsSha256");
        assertThat(components(TokenPrice.class)).containsExactly("inputPerMtok", "outputPerMtok");
    }

    // Spec: extraction-schema / Requirement: Ajustes y precios de la fábrica / Scenario: Precio negativo o ausente rechazado
    @Test
    void precioNegativoOAusenteRechazado() {
        assertThatThrownBy(() -> new TokenPrice(new BigDecimal("-0.01"), BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TokenPrice(new BigDecimal("2"), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TokenPrice(null, BigDecimal.TEN)).isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Ajustes y precios de la fábrica / Scenario: Precio cero admitido
    @Test
    void precioCeroAdmitido() {
        TokenPrice price = new TokenPrice(BigDecimal.ZERO, BigDecimal.ZERO);
        assertThat(price.inputPerMtok()).isEqualByComparingTo("0");
        assertThat(price.outputPerMtok()).isEqualByComparingTo("0");
    }

    static Stream<Supplier<ExtractorSettings>> ajustesNoValidos() {
        Duration t = Duration.ofSeconds(600);
        return Stream.of(
                () -> new ExtractorSettings("  ", true, "low", 16000, 0, t, "v1", "v1", ZEROS),
                () -> new ExtractorSettings("anthropic", true, null, 16000, 0, t, "v1", "v1", ZEROS),
                () -> new ExtractorSettings("anthropic", true, "low", 0, 0, t, "v1", "v1", ZEROS),
                () -> new ExtractorSettings("anthropic", true, "low", 16000, -1, t, "v1", "v1", ZEROS),
                () -> new ExtractorSettings("anthropic", true, "low", 16000, 0, Duration.ZERO, "v1", "v1", ZEROS),
                () -> new ExtractorSettings("anthropic", true, "low", 16000, 0, t, "", "v1", ZEROS),
                () -> new ExtractorSettings("anthropic", true, "low", 16000, 0, t, "v1", "v1", "abc"));
    }

    // Spec: extraction-schema / Requirement: Ajustes y precios de la fábrica / Scenario: Ajustes no válidos rechazados
    @ParameterizedTest
    @MethodSource("ajustesNoValidos")
    void ajustesNoValidosRechazados(Supplier<ExtractorSettings> settings) {
        assertThatThrownBy(settings::get).isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Ajustes y precios de la fábrica
    @Test
    void ajustesValidos() {
        assertThatCode(() -> new ExtractorSettings("anthropic", true, "low", 16000, 0, Duration.ofSeconds(600), "v1",
                "v1", ZEROS)).doesNotThrowAnyException();
    }
}
