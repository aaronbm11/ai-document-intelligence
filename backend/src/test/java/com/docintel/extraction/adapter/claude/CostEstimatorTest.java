package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CostEstimatorTest {

    /** Estimador con los precios y el modelo de la configuración, como lo crea el extractor. */
    private static CostEstimator estimatorFor(ClaudeProperties properties) {
        return new CostEstimator(properties.pricing(), properties.model());
    }

    // Spec: claude-extraction / Requirement: Coste estimado / Scenario: Coste con Opus
    @Test
    void costeConOpus() {
        CostEstimator estimator = estimatorFor(TestClaudeProperties.defaults().model("claude-opus-5-5").build());

        assertThat(estimator.estimate(1200, 350)).isEqualByComparingTo("0.0118");
    }

    // Spec: claude-extraction / Requirement: Coste estimado / Scenario: Coste con Haiku
    @Test
    void costeConHaiku() {
        CostEstimator estimator = estimatorFor(TestClaudeProperties.defaults().model("claude-haiku-5-5").build());

        assertThat(estimator.estimate(1200, 350)).isEqualByComparingTo("0.000295");
    }

    // Spec: claude-extraction / Requirement: Coste estimado / Scenario: Cero tokens
    @Test
    void ceroTokens() {
        CostEstimator estimator = estimatorFor(TestClaudeProperties.defaults().build());

        assertThat(estimator.estimate(0, 0)).isEqualByComparingTo("0");
    }

    // Spec: claude-extraction / Requirement: Coste estimado
    @Test
    void costeExactoSinRedondeo() {
        CostEstimator estimator = estimatorFor(TestClaudeProperties.defaults().build());

        assertThat(estimator.estimate(1200, 16000)).isEqualByComparingTo("0.3248");
        assertThat(estimator.estimate(1, 0)).isEqualByComparingTo("0.000004");
    }

    // Spec: claude-extraction / Requirement: Coste estimado / Scenario: Modelo sin precio
    @Test
    void modeloSinPrecioDaNull() {
        CostEstimator estimator = estimatorFor(TestClaudeProperties.defaults().model("claude-nuevo-6").build());

        assertThat(estimator.estimate(1200, 350)).isNull();
    }

    // Spec: claude-classification / Requirement: Metadatos y coste de la clasificación / Scenario: Metadatos completos con Haiku
    @Test
    void costeDeUnaClasificacionConHaiku() {
        CostEstimator estimator = new CostEstimator(ClaudeProperties.defaultPricing(), "claude-haiku-5-5");

        assertThat(estimator.estimate(1000, 50)).isEqualByComparingTo("0.000125");
    }
}
