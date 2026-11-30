package com.docintel.extraction.internal;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normaliza importes, cantidades y pesos a {@link BigDecimal} exacto, sin pasar nunca por {@code double}.
 *
 * <p>Algoritmo (ver design.md, decisión 5): se quitan los espacios exteriores y el símbolo {@code €} o un código
 * ISO 4217 delante o detrás (sin deducir moneda). Después: signo {@code -} opcional; solo cifras, {@code .},
 * {@code ,} y espacios; el espacio interior siempre es separador de miles; si aparecen {@code .} y {@code ,}, el
 * último es el decimal; un único tipo de separador repetido es de miles; un separador único seguido de exactamente
 * 3 cifras con parte entera de 1 a 3 cifras distinta de {@code 0} es ambiguo; los grupos de miles tienen 3 cifras
 * (el primero, de 1 a 3).
 */
final class AmountParser {

    private static final String SPACES = "   ";
    private static final Pattern LEADING_CODE = Pattern.compile("^([A-Za-z]{3})(.*)$", Pattern.DOTALL);
    private static final Pattern TRAILING_CODE = Pattern.compile("^(.*?)([A-Za-z]{3})$", Pattern.DOTALL);
    private static final Pattern ALLOWED_BODY = Pattern.compile("\\d([\\d.,   ]*\\d)?");

    private AmountParser() {}

    /** Importe que puede llevar {@code €} o un código ISO 4217 delante o detrás. */
    static Optional<BigDecimal> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        return parseNumber(stripCurrency(Spaces.strip(text)));
    }

    /** Número sin símbolo de moneda. Vacío si el texto no se puede interpretar sin ambigüedad. */
    static Optional<BigDecimal> parseNumber(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String s = Spaces.strip(text);
        String sign = "";
        if (s.startsWith("-")) {
            sign = "-";
            s = s.substring(1);
        }
        if (!ALLOWED_BODY.matcher(s).matches()) {
            return Optional.empty();
        }
        boolean hasSpace = s.chars().anyMatch(c -> SPACES.indexOf(c) >= 0);
        // Todos los espacios son el mismo separador de miles: se unifican en ' '.
        s = s.replace(' ', ' ').replace(' ', ' ');
        int dots = count(s, '.');
        int commas = count(s, ',');

        Character thousands = hasSpace ? Character.valueOf(' ') : null;
        Character decimal = null;
        if (dots > 0 && commas > 0) {
            char last = s.lastIndexOf('.') > s.lastIndexOf(',') ? '.' : ',';
            char other = last == '.' ? ',' : '.';
            if (thousands != null) {
                return Optional.empty(); // dos tipos de separador de miles
            }
            decimal = last;
            thousands = other;
        } else if (dots + commas > 1) {
            if (thousands != null) {
                return Optional.empty(); // dos tipos de separador de miles
            }
            thousands = dots > 0 ? '.' : ',';
        } else if (dots + commas == 1) {
            char separator = dots == 1 ? '.' : ',';
            int index = s.indexOf(separator);
            String integerPart = s.substring(0, index).replace(" ", "");
            String fraction = s.substring(index + 1);
            boolean ambiguous = fraction.length() == 3
                    && integerPart.length() >= 1 && integerPart.length() <= 3
                    && !integerPart.equals("0");
            if (ambiguous) {
                return Optional.empty();
            }
            decimal = separator;
        }

        String integerPart = s;
        String fraction = null;
        if (decimal != null) {
            int index = s.indexOf(decimal);
            if (index != s.lastIndexOf(decimal)) {
                return Optional.empty();
            }
            integerPart = s.substring(0, index);
            fraction = s.substring(index + 1);
            if (fraction.isEmpty() || !fraction.chars().allMatch(Character::isDigit)) {
                return Optional.empty();
            }
        }
        String integerDigits = thousands == null ? integerPart : joinGroups(integerPart, thousands);
        if (integerDigits == null || integerDigits.isEmpty() || !integerDigits.chars().allMatch(Character::isDigit)) {
            return Optional.empty();
        }
        String canonical = sign + integerDigits + (fraction == null ? "" : "." + fraction);
        return Optional.of(new BigDecimal(canonical));
    }

    /** Une los grupos de miles comprobando que el primero tiene de 1 a 3 cifras y los demás exactamente 3. */
    private static String joinGroups(String integerPart, char thousands) {
        String[] groups = integerPart.split(Pattern.quote(String.valueOf(thousands)), -1);
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < groups.length; i++) {
            String group = groups[i];
            boolean validLength = i == 0 ? group.length() >= 1 && group.length() <= 3 : group.length() == 3;
            if (!validLength || !group.chars().allMatch(Character::isDigit)) {
                return null;
            }
            digits.append(group);
        }
        return digits.toString();
    }

    private static String stripCurrency(String text) {
        String s = text;
        if (s.startsWith("€")) {
            s = Spaces.strip(s.substring(1));
        } else {
            Matcher leading = LEADING_CODE.matcher(s);
            if (leading.matches() && isIsoCurrency(leading.group(1))) {
                s = Spaces.strip(leading.group(2));
            }
        }
        if (s.endsWith("€")) {
            s = Spaces.strip(s.substring(0, s.length() - 1));
        } else {
            Matcher trailing = TRAILING_CODE.matcher(s);
            if (trailing.matches() && isIsoCurrency(trailing.group(2))) {
                s = Spaces.strip(trailing.group(1));
            }
        }
        return s;
    }

    static boolean isIsoCurrency(String code) {
        try {
            Currency.getInstance(code.toUpperCase(Locale.ROOT));
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static int count(String s, char c) {
        return (int) s.chars().filter(ch -> ch == c).count();
    }
}
