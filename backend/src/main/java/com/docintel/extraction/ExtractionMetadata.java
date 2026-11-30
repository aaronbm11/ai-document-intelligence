package com.docintel.extraction;

import java.math.BigDecimal;

/**
 * Metadatos de una extracción realizada por un proveedor de LLM: proveedor, modelo exacto, versión de prompt,
 * tokens, latencia y coste estimado en USD (anulable).
 */
public record ExtractionMetadata(
        String provider,
        String model,
        String promptVersion,
        long inputTokens,
        long outputTokens,
        long latencyMillis,
        BigDecimal estimatedCostUsd) {

    public ExtractionMetadata {
        requireText(provider, "provider");
        requireText(model, "model");
        requireText(promptVersion, "promptVersion");
        requireNonNegative(inputTokens, "inputTokens");
        requireNonNegative(outputTokens, "outputTokens");
        requireNonNegative(latencyMillis, "latencyMillis");
        if (estimatedCostUsd != null && estimatedCostUsd.signum() < 0) {
            throw new IllegalArgumentException("estimatedCostUsd no puede ser negativo: " + estimatedCostUsd);
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " no puede ser nulo ni estar en blanco");
        }
    }

    private static void requireNonNegative(long value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " no puede ser negativo: " + value);
        }
    }
}
