package com.docintel.evaluation;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Recuento con su porcentaje: {@code numerator ÷ denominator}, con un decimal y redondeo {@code HALF_UP}. */
public record Ratio(int numerator, int denominator) {

    public Ratio {
        if (numerator < 0 || denominator < 0) {
            throw new IllegalArgumentException("un recuento no puede ser negativo");
        }
    }

    /** Porcentaje con un decimal, o {@code null} sin denominador. */
    public BigDecimal percent() {
        if (denominator == 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP);
    }
}
