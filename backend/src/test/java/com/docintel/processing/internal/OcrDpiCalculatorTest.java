package com.docintel.processing.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class OcrDpiCalculatorTest {

    private final OcrDpiCalculator calculator = new OcrDpiCalculator(300, 40_000_000L, 150);

    @Test
    void ejemplosDelDiseno() {
        assertThat(calculator.effectiveDpi(595, 842)).isEqualTo(OptionalInt.of(300));
        assertThat(calculator.effectiveDpi(1684, 2384)).isEqualTo(OptionalInt.of(227));
        assertThat(calculator.effectiveDpi(14400, 14400)).isEmpty();
        assertThat(new OcrDpiCalculator(300, 1_000_000L, 150).effectiveDpi(595, 842)).isEmpty();
    }

    @Test
    void dpiMinimoIncluido() {
        // 150 DPI exactos: 72 × sqrt(max / área) = 150 con max = área × (150/72)².
        long max = Math.round(1000.0 * 1000.0 * (150.0 / 72.0) * (150.0 / 72.0));
        assertThat(new OcrDpiCalculator(300, max, 150).effectiveDpi(1000, 1000)).isEqualTo(OptionalInt.of(150));
    }
}
