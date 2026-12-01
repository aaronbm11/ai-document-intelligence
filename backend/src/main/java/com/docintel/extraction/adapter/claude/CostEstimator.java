package com.docintel.extraction.adapter.claude;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

/**
 * Coste estimado en USD: {@code entrada × precioEntrada / 10⁶ + salida × precioSalida / 10⁶}, en {@link BigDecimal}
 * exacto, con los precios del modelo indicado (el configurado para la extracción o para la clasificación). Sin
 * precio para ese modelo, {@code null}.
 */
final class CostEstimator {

    private final ClaudeProperties.ModelPrice price;

    /**
     * @param pricing precios por modelo en USD por millón de tokens
     * @param model modelo cuyo precio se aplica
     */
    CostEstimator(Map<String, ClaudeProperties.ModelPrice> pricing, String model) {
        Objects.requireNonNull(pricing, "pricing");
        Objects.requireNonNull(model, "model");
        this.price = pricing.get(model);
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
