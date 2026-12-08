package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class LlmModelTest {

    // Spec: processing-progress / Requirement: Modelo que va a trabajar / Scenario: Datos del modelo en blanco
    @Test
    void datosDelModeloEnBlanco() {
        assertThatIllegalArgumentException().isThrownBy(() -> new LlmModel(" ", "claude-opus-5-5"));
        assertThatIllegalArgumentException().isThrownBy(() -> new LlmModel("anthropic", null));
    }

    // Spec: processing-progress / Requirement: Modelo que va a trabajar
    @Test
    void losPuertosNoConocenSuModeloPorDefecto() {
        DocumentClassifier classifier = pageTexts -> null;
        DocumentExtractor extractor = (type, pageTexts) -> null;

        assertThat(classifier.model()).isEmpty();
        assertThat(extractor.model()).isEmpty();
    }
}
