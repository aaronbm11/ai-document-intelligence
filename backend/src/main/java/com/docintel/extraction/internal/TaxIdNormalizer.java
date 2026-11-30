package com.docintel.extraction.internal;

import java.util.Locale;
import java.util.Optional;

/**
 * Normaliza NIF/CIF/NIE: mayúsculas, sin espacios, guiones ni puntos y, después, sin el prefijo de país {@code ES}.
 * No comprueba el carácter de control (eso es de la validación). Otros prefijos de país se conservan.
 */
final class TaxIdNormalizer {

    private TaxIdNormalizer() {}

    /** Vacío solo si no queda ningún carácter tras la limpieza. */
    static Optional<String> normalize(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String cleaned = text.toUpperCase(Locale.ROOT).replaceAll("[\\s\\u00A0\\u202F.\\-]+", "");
        if (cleaned.startsWith("ES")) {
            cleaned = cleaned.substring(2);
        }
        return cleaned.isEmpty() ? Optional.empty() : Optional.of(cleaned);
    }
}
