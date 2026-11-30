package com.docintel.extraction.internal;

/** Limpieza común de espacios exteriores para los parsers de valores brutos. */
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

    static boolean isSpace(char c) {
        return Character.isWhitespace(c) || NON_BREAKING.indexOf(c) >= 0;
    }
}
