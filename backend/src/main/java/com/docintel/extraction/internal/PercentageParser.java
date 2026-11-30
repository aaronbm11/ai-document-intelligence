package com.docintel.extraction.internal;

import java.math.BigDecimal;
import java.util.Optional;

/** Normaliza tipos impositivos a decimal en tanto por ciento: quita {@code %} y espacios y reutiliza el parser de importes. */
final class PercentageParser {

    private PercentageParser() {}

    static Optional<BigDecimal> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String cleaned = text.replace("%", "").replaceAll("[\\s\\u00A0\\u202F]+", "");
        return AmountParser.parseNumber(cleaned);
    }
}
