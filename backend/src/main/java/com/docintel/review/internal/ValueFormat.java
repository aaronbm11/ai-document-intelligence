package com.docintel.review.internal;

import com.docintel.review.ReviewErrorCode;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Currency;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Formato de los valores que escribe una persona, según el campo. Es más estricto que el de la extracción, que acepta
 * los formatos ambiguos del papel: aquí solo vale el canónico ({@code 1250.50}, {@code 2026-11-27}).
 */
enum ValueFormat {
    DECIMAL("-?(0|[1-9][0-9]{0,14})(\\.[0-9]{1,6})?", BigDecimal::new),
    DATE("[0-9]{4}-[0-9]{2}-[0-9]{2}", LocalDate::parse),
    INTEGER("0|[1-9][0-9]{0,8}", Integer::valueOf),
    /** La extracción solo admite {@code true} o ausente. */
    AFFIRMATIVE("true", Boolean::valueOf),
    CURRENCY("[A-Z]{3}", code -> Currency.getInstance(code).getCurrencyCode()),
    TAX_ID("[A-Z0-9]{1,20}", Function.identity()),
    TEXT(".+", Function.identity());

    static final int MAX_LENGTH = 500;

    /** Valor leído, o el error: uno de los dos es nulo. */
    record Parsed(Object value, ReviewErrorCode error) {}

    private final Pattern pattern;
    private final Function<String, ?> parser;

    ValueFormat(String regex, Function<String, ?> parser) {
        this.pattern = Pattern.compile(regex);
        this.parser = parser;
    }

    /** Formato del campo hoja de un record de la extracción, declarado como {@code ExtractedField<T>}. */
    static ValueFormat of(RecordComponent leaf) {
        Class<?> type = (Class<?>) ((ParameterizedType) leaf.getGenericType()).getActualTypeArguments()[0];
        if (type == BigDecimal.class) {
            return DECIMAL;
        }
        if (type == LocalDate.class) {
            return DATE;
        }
        if (type == Integer.class) {
            return INTEGER;
        }
        if (type == Boolean.class) {
            return AFFIRMATIVE;
        }
        if (type == String.class) {
            return switch (leaf.getName()) {
                case "currency" -> CURRENCY;
                case "taxId" -> TAX_ID;
                default -> TEXT;
            };
        }
        throw new IllegalStateException("tipo de campo no previsto en " + leaf.getName() + ": " + type);
    }

    Parsed parse(String text) {
        TextRules.Checked checked = TextRules.check(text, MAX_LENGTH);
        if (checked.error() != null) {
            return new Parsed(null, checked.error());
        }
        if (pattern.matcher(checked.value()).matches()) {
            try {
                return new Parsed(parser.apply(checked.value()), null);
            } catch (DateTimeException | IllegalArgumentException e) {
                // Fecha inexistente o código que no es de ISO 4217.
            }
        }
        return new Parsed(null, ReviewErrorCode.INVALID_FORMAT);
    }

    /** Valor en formato canónico, o {@code null} si es nulo. */
    static String canonical(Object value) {
        return switch (value) {
            case null -> null;
            case BigDecimal decimal -> decimal.toPlainString();
            default -> value.toString();
        };
    }
}
