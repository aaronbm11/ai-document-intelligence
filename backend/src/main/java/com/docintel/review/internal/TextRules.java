package com.docintel.review.internal;

import com.docintel.review.ReviewErrorCode;

/**
 * Reglas de los textos que escribe una persona (valores, nombre y motivo). Se comprueban en este orden: quitar los
 * espacios exteriores, vacío, caracteres y longitud, que se cuenta en puntos de código.
 */
public final class TextRules {

    private TextRules() {}

    /** Texto sin espacios exteriores, o el error: uno de los dos es nulo. */
    public record Checked(String value, ReviewErrorCode error) {}

    /** Comprueba un texto; {@code null} o en blanco es {@code REQUIRED}. */
    public static Checked check(String text, int maxLength) {
        String stripped = text == null ? "" : strip(text);
        if (stripped.isEmpty()) {
            return new Checked(null, ReviewErrorCode.REQUIRED);
        }
        if (stripped.codePoints().anyMatch(TextRules::isForbidden)) {
            return new Checked(null, ReviewErrorCode.INVALID_CHARACTERS);
        }
        if (stripped.codePointCount(0, stripped.length()) > maxLength) {
            return new Checked(null, ReviewErrorCode.TOO_LONG);
        }
        return new Checked(stripped, null);
    }

    private static String strip(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    /** Espacio exterior: lo que reconoce {@link Character#isWhitespace(char)}, más U+00A0 y U+202F. */
    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || c == 0x00A0 || c == 0x202F;
    }

    /** Categorías Unicode {@code Cc}, {@code Cf}, {@code Cs}, {@code Zl} y {@code Zp}. */
    private static boolean isForbidden(int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.LINE_SEPARATOR,
                    Character.PARAGRAPH_SEPARATOR -> true;
            default -> false;
        };
    }
}
