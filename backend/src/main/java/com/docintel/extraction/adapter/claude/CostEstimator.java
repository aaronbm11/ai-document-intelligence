package com.docintel.extraction.adapter.claude;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Coste estimado en USD: {@code entrada × precioEntrada / 10⁶ + salida × precioSalida / 10⁶}, en {@link BigDecimal}
 * exacto, con los precios del modelo configurado. Sin precio para ese modelo, {@code null}.
 */
final class CostEstimator {

    private final ClaudeProperties.ModelPrice price;

    CostEstimator(ClaudeProperties properties) {
        Objects.requireNonNull(properties, "properties");
        this.price = properties.pricing().get(properties.model());
    }

    /** Coste de la llamada, o {@code null} si el modelo configurado no tiene precio. */
    BigDecimal estimate(long inputTokens, long outputTokens) {
        if (price == null) {
            return null;
        }
        BigDecimal input = BigDecimal.valueOf(inputTokens).multiply(price.inputPerMtok());
        BigDecimal output = BigDecimal.valueOf(outputTokens).multiply(price.outputPerMtok());
        return input.add(output).movePointLeft(6);
    }
}
