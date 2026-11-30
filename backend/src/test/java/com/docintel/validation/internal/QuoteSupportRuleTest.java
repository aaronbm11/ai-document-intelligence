package com.docintel.validation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.ExtractedField;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QuoteSupportRuleTest {

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita
    @Test
    void normalizaEspaciosDurosTabuladoresYSaltosDeLinea() {
        var field = new ExtractedField<>("181,50", 1, "total 181,50 €");

        assertThat(QuoteSupportRule.isSupported(field, Map.of(1, "  TOTAL\t\n 181,50   € "))).isTrue();
    }
}
