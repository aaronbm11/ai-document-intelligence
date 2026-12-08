package com.docintel.extraction;

/**
 * Proveedor y modelo configurados para una llamada al LLM que todavía no se ha hecho. El modelo exacto que respondió va
 * en {@link ExtractionMetadata}.
 */
public record LlmModel(String provider, String model) {

    public LlmModel {
        requireText(provider, "provider");
        requireText(model, "model");
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " no puede ser nulo ni estar en blanco");
        }
    }
}
