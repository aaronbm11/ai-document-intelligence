package com.docintel.extraction;

import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Ajustes comunes de los extractores de una {@link DocumentExtractorFactory}. Los valores se validan al construir; un
 * valor no válido produce {@link IllegalArgumentException}.
 *
 * @param provider proveedor (por ejemplo {@code anthropic}), no en blanco
 * @param configured si hay clave del proveedor
 * @param effort nivel de esfuerzo tal como se envía al proveedor, no en blanco
 * @param maxTokens máximo de tokens de salida, mayor que 0
 * @param maxRetries reintentos del cliente, no negativo
 * @param timeout tiempo máximo de cada llamada, positivo
 * @param invoicePromptVersion versión del prompt de factura, no en blanco
 * @param deliveryNotePromptVersion versión del prompt de albarán, no en blanco
 * @param promptsSha256 SHA-256 de los prompts y esquemas que se envían: 64 cifras hexadecimales en minúsculas
 */
public record ExtractorSettings(
        String provider,
        boolean configured,
        String effort,
        int maxTokens,
        int maxRetries,
        Duration timeout,
        String invoicePromptVersion,
        String deliveryNotePromptVersion,
        String promptsSha256) {

    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");

    public ExtractorSettings {
        requireText(provider, "provider");
        requireText(effort, "effort");
        if (maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens debe ser mayor que 0: " + maxTokens);
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries no puede ser negativo: " + maxRetries);
        }
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout debe ser positivo: " + timeout);
        }
        requireText(invoicePromptVersion, "invoicePromptVersion");
        requireText(deliveryNotePromptVersion, "deliveryNotePromptVersion");
        if (promptsSha256 == null || !SHA256.matcher(promptsSha256).matches()) {
            throw new IllegalArgumentException(
                    "promptsSha256 debe tener 64 cifras hexadecimales en minúsculas: " + promptsSha256);
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " no puede ser nulo ni estar en blanco");
        }
    }
}
