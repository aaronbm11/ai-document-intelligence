package com.docintel.processing.internal;

/**
 * Detecta las páginas sin texto útil: las que tienen menos de {@code minNativeChars} caracteres no blancos. Es blanco
 * todo carácter que {@link Character#isWhitespace(char)} reconoce más el espacio duro (U+00A0) y el espacio fino de no
 * separación (U+202F), la misma noción de «en blanco» que el resto del backend.
 */
public final class UsefulTextDetector {

    private final int minNativeChars;

    public UsefulTextDetector(int minNativeChars) {
        if (minNativeChars < 1) {
            throw new IllegalArgumentException("minNativeChars debe ser ≥ 1: " + minNativeChars);
        }
        this.minNativeChars = minNativeChars;
    }

    /** Indica si el texto tiene al menos {@code minNativeChars} caracteres no blancos. */
    public boolean hasUsefulText(String text) {
        return countNonBlank(text) >= minNativeChars;
    }

    /** Número de caracteres no blancos del texto. */
    public static int countNonBlank(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!isBlank(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    /** Indica si el texto está vacío o solo tiene caracteres blancos. */
    public static boolean isBlank(String text) {
        return countNonBlank(text) == 0;
    }

    static boolean isBlank(char c) {
        return Character.isWhitespace(c) || c == '\u00A0' || c == '\u202F';
    }
}
