package com.docintel.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.TokenPrice;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Estimaciones de coste y tope de gasto. */
class CostEstimateTest {

    static final TokenPrice OPUS = new TokenPrice(new BigDecimal("4"), new BigDecimal("20"));
    static final TokenPrice SONNET = new TokenPrice(new BigDecimal("2"), new BigDecimal("10"));
    static final TokenPrice HAIKU = new TokenPrice(new BigDecimal("0.10"), new BigDecimal("0.50"));

    // Spec: model-evaluation / Requirement: Coste esperado de referencia / Scenario: Esperado de una factura con Sonnet
    @Test
    void esperadoDeUnaFacturaConSonnet() {
        assertThat(CostEstimate.expectedReference(DocumentType.INVOICE, 1500, 4, SONNET, HAIKU))
                .isEqualByComparingTo("0.0186");
    }

    // Spec: model-evaluation / Requirement: Coste esperado de referencia / Scenario: Esperado de un no soportado
    @Test
    void esperadoDeUnNoSoportado() {
        for (TokenPrice model : new TokenPrice[] {OPUS, SONNET, HAIKU}) {
            assertThat(CostEstimate.expectedReference(DocumentType.UNSUPPORTED, 900, 0, model, HAIKU))
                    .isEqualByComparingTo("0.00018");
        }
    }

    // Spec: model-evaluation / Requirement: Coste esperado de referencia / Scenario: Texto largo en la clasificación
    @Test
    void textoLargoEnLaClasificacion() {
        assertThat(CostEstimate.expectedReference(DocumentType.UNSUPPORTED, 30_000, 0, OPUS, HAIKU))
                .isEqualByComparingTo("0.0004167");
    }

    // Spec: model-evaluation / Requirement: Coste esperado calibrado / Scenario: Esperado calibrado
    @Test
    void esperadoCalibrado() {
        assertThat(CostEstimate.calibrated(new BigDecimal("0.40"), new BigDecimal("0.05"), new BigDecimal("0.04")))
                .isEqualByComparingTo("0.50");
    }

    // Spec: model-evaluation / Requirement: Coste en el peor caso / Scenario: Peor caso con Opus
    @Test
    void peorCasoConOpus() {
        WorstCase worst = CostEstimate.worstCase(1200, OPUS, HAIKU, 16_000);
        assertThat(worst.total()).isEqualByComparingTo("0.34686");
        assertThat(worst.extraction()).isEqualByComparingTo("0.3384");
    }

    // Spec: model-evaluation / Requirement: Tope de gasto acumulado / Scenario: Tope superado por el siguiente documento
    @Test
    void topeSuperadoPorElSiguienteDocumento() {
        assertThat(CostEstimate.withinCap(new BigDecimal("3.70"), new BigDecimal("0.34686"), new BigDecimal("4.00")))
                .isFalse();
    }

    // Spec: model-evaluation / Requirement: Tope de gasto acumulado / Scenario: Tope alcanzado justo
    @Test
    void topeAlcanzadoJusto() {
        assertThat(CostEstimate.withinCap(new BigDecimal("3.65314"), new BigDecimal("0.34686"),
                new BigDecimal("4.00"))).isTrue();
    }
}
