package com.docintel.extraction.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente
class SpacesTest {

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", " \t", "\n\r", "\u00A0\u202F"})
    void unTextoVacioOFormadoSoloPorEspaciosEstaEnBlanco(String text) {
        assertThat(Spaces.isBlank(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {" a ", " - ", "\u2007", "\u200B"})
    void unTextoConAlgunOtroCaracterNoEstaEnBlanco(String text) {
        assertThat(Spaces.isBlank(text)).isFalse();
    }
}
