package com.docintel.extraction.internal;

import java.util.Locale;
import java.util.Optional;

/** Normaliza la moneda a un código ISO 4217 en mayúsculas; {@code €} se interpreta como {@code EUR}. */
final class CurrencyParser {

    private CurrencyParser() {}

    static Optional<String> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String trimmed = Spaces.strip(text);
        if (trimmed.equals("€")) {
            return Optional.of("EUR");
        }
        if (trimmed.matches("[A-Za-z]{3}") && AmountParser.isIsoCurrency(trimmed)) {
            return Optional.of(trimmed.toUpperCase(Locale.ROOT));
        }
        return Optional.empty();
    }
}
