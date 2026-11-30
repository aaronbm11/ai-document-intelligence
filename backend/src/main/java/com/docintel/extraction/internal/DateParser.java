package com.docintel.extraction.internal;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normaliza fechas a {@link LocalDate}. Formatos aceptados (siempre día antes que mes): {@code d/M/uuuu},
 * {@code d-M-uuuu}, {@code d.M.uuuu}, {@code uuuu-MM-dd} y {@code d de <mes> de uuuu} con el mes en español.
 * Todos se resuelven en modo estricto, que rechaza fechas inexistentes.
 */
final class DateParser {

    private static final List<DateTimeFormatter> NUMERIC_FORMATS = List.of(
            strict("d/M/uuuu"), strict("d-M-uuuu"), strict("d.M.uuuu"), strict("uuuu-MM-dd"));

    private static final Pattern TEXT_MONTH =
            Pattern.compile("(\\d{1,2})\\s+de\\s+(\\p{L}+)\\s+de\\s+(\\d{4})", Pattern.CASE_INSENSITIVE);

    /** Tabla propia de meses en español: no depende de los datos de locale de la JVM. */
    private static final Map<String, Integer> SPANISH_MONTHS = Map.ofEntries(
            Map.entry("enero", 1), Map.entry("febrero", 2), Map.entry("marzo", 3), Map.entry("abril", 4),
            Map.entry("mayo", 5), Map.entry("junio", 6), Map.entry("julio", 7), Map.entry("agosto", 8),
            Map.entry("septiembre", 9), Map.entry("octubre", 10), Map.entry("noviembre", 11),
            Map.entry("diciembre", 12));

    private DateParser() {}

    /** Devuelve la fecha normalizada o vacío si el texto no es una fecha válida en un formato aceptado. */
    static Optional<LocalDate> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String trimmed = Spaces.strip(text);
        for (DateTimeFormatter format : NUMERIC_FORMATS) {
            try {
                return Optional.of(LocalDate.parse(trimmed, format));
            } catch (DateTimeParseException e) {
                // Se prueba el siguiente formato.
            }
        }
        return parseTextMonth(trimmed);
    }

    private static Optional<LocalDate> parseTextMonth(String text) {
        Matcher matcher = TEXT_MONTH.matcher(text);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        Integer month = SPANISH_MONTHS.get(matcher.group(2).toLowerCase(Locale.ROOT));
        if (month == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.of(
                    Integer.parseInt(matcher.group(3)), month, Integer.parseInt(matcher.group(1))));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    private static DateTimeFormatter strict(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    }
}
