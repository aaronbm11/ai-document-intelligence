package com.docintel.extraction.internal;

/**
 * Noción común de espacio para la normalización de valores brutos: limpieza de espacios exteriores en los parsers y
 * detección de textos en blanco (que equivalen a un campo ausente). Es espacio todo carácter que
 * {@link Character#isWhitespace(char)} reconoce más el espacio duro (U+00A0) y el estrecho (U+202F).
 */
final class Spaces {

    /** Espacios no estándar que aparecen en texto extraído de PDF: espacio duro (U+00A0) y estrecho (U+202F). */
    static final String NON_BREAKING = "  ";

    private Spaces() {}

    /** Quita los espacios exteriores, incluidos el espacio duro (U+00A0) y el estrecho (U+202F). */
    static String strip(String text) {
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

    /** Indica si el texto está vacío o formado solo por espacios según {@link #isSpace(char)}. */
    static boolean isBlank(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (!isSpace(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static boolean isSpace(char c) {
        return Character.isWhitespace(c) || NON_BREAKING.indexOf(c) >= 0;
    }
}
