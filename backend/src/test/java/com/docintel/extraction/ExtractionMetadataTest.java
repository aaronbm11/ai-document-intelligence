package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.internal.RawExtractionNormalizer;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ExtractionMetadataTest {

    private static ExtractionMetadata metadata(
            String provider, String model, String promptVersion, long inputTokens, BigDecimal cost) {
        return new ExtractionMetadata(provider, model, promptVersion, inputTokens, 350, 2300, cost);
    }

    // Spec: extraction-schema / Requirement: Metadatos de la extracción / Scenario: Metadatos completos
    @Test
    void metadatosCompletos() {
        InvoiceExtraction invoice = new RawExtractionNormalizer()
                .normalizeInvoice(RawFixtures.load(RawFixtures.INVOICE_F_2026_001));
        var metadata = new ExtractionMetadata(
                "anthropic", "modelo-de-prueba", "invoice/v1", 1200, 350, 2300, new BigDecimal("0.0123"));

        InvoiceExtraction withMetadata = invoice.withMetadata(metadata);

        assertThat(withMetadata.metadata()).hasValueSatisfying(m -> {
            assertThat(m.provider()).isEqualTo("anthropic");
            assertThat(m.model()).isEqualTo("modelo-de-prueba");
            assertThat(m.promptVersion()).isEqualTo("invoice/v1");
            assertThat(m.inputTokens()).isEqualTo(1200);
            assertThat(m.outputTokens()).isEqualTo(350);
            assertThat(m.latencyMillis()).isEqualTo(2300);
            assertThat(m.estimatedCostUsd()).isEqualTo(new BigDecimal("0.0123"));
        });
        assertThat(withMetadata.number()).isEqualTo(invoice.number());
    }

    @Test
    void elCosteEstimadoEsAnulable() {
        assertThat(metadata("anthropic", "modelo-de-prueba", "invoice/v1", 0, null).estimatedCostUsd()).isNull();
    }

    // Spec: extraction-schema / Requirement: Metadatos de la extracción / Scenario: Tokens negativos rechazados
    @Test
    void tokensNegativosRechazados() {
        assertThatThrownBy(() -> metadata("anthropic", "modelo-de-prueba", "invoice/v1", -1, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExtractionMetadata("anthropic", "m", "invoice/v1", 1, -1, 1, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExtractionMetadata("anthropic", "m", "invoice/v1", 1, 1, -1, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Metadatos de la extracción / Scenario: Modelo en blanco rechazado
    @Test
    void modeloEnBlancoRechazado() {
        assertThatThrownBy(() -> metadata("anthropic", "", "invoice/v1", 1200, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Metadatos de la extracción / Scenario: Versión de prompt nula o en blanco rechazada
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "  ")
    void versionDePromptNulaOEnBlancoRechazada(String promptVersion) {
        assertThatThrownBy(() -> metadata("anthropic", "modelo-de-prueba", promptVersion, 1200, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Metadatos de la extracción / Scenario: Coste estimado negativo rechazado
    @Test
    void costeEstimadoNegativoRechazado() {
        assertThatThrownBy(() -> metadata("anthropic", "modelo-de-prueba", "invoice/v1", 1200, new BigDecimal("-0.01")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
