package com.docintel.processing.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class UsefulTextDetectorTest {

    private final UsefulTextDetector detector = new UsefulTextDetector(10);

    // Spec: pdf-text-extraction / Requirement: Detección de páginas sin texto útil / Scenario: Espacios duros no cuentan
    @Test
    void espaciosDurosNoCuentan() {
        String text = "P\u00E1g.\u00A01\u202F \t\n";

        assertThat(UsefulTextDetector.countNonBlank(text)).isEqualTo(5);
        assertThat(detector.hasUsefulText(text)).isFalse();
    }

    @Test
    void umbralInclusivo() {
        assertThat(detector.hasUsefulText("ABCDE 12345")).isTrue();
        assertThat(detector.hasUsefulText("ABCD 12345")).isFalse();
        assertThat(detector.hasUsefulText("")).isFalse();
        assertThat(UsefulTextDetector.isBlank(" \n\t\u00A0")).isTrue();
        assertThat(UsefulTextDetector.isBlank(" x ")).isFalse();
    }

    @Test
    void umbralNoValido() {
        assertThatThrownBy(() -> new UsefulTextDetector(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizaFinalesDeLinea() {
        assertThat(NativeTextReader.normalizeLineEndings("a\r\nb\rc\nd")).isEqualTo("a\nb\nc\nd");
    }
}
