package com.docintel.document.api;

import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;

/**
 * Cabecera {@code Content-Disposition} de la descarga de un PDF: {@code inline}, con el nombre original saneado en
 * {@code filename*}. El nombre viene de fuera: no puede traer rutas, saltos de línea ni caracteres que confundan al
 * sistema de ficheros o a quien lo lee, y siempre acaba en {@code .pdf}. El nombre guardado no cambia.
 */
final class PdfContentDisposition {

    private static final int MAX_LENGTH = 100;
    private static final String DEFAULT_NAME = "documento";
    private static final String EXTENSION = ".pdf";
    private static final String REPLACED = "\"<>:|?*;%";

    private PdfContentDisposition() {}

    /** @param fileName nombre original, o {@code null} */
    static String header(String fileName) {
        return ContentDisposition.inline().filename(sanitize(fileName), StandardCharsets.UTF_8).build().toString();
    }

    /** Los pasos, en el orden del requisito «Nombre saneado del PDF». */
    private static String sanitize(String fileName) {
        String name = fileName == null ? "" : fileName;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = replaceCharacters(name);
        if (name.regionMatches(true, name.length() - EXTENSION.length(), EXTENSION, 0, EXTENSION.length())) {
            name = name.substring(0, name.length() - EXTENSION.length());
        }
        name = truncate(stripSpacesAndDots(name));
        return (name.isEmpty() ? DEFAULT_NAME : name) + EXTENSION;
    }

    /** Quita {@code Cc}, {@code Cf}, {@code Cs}, {@code Zl} y {@code Zp} (Unicode) y cambia los reservados. */
    private static String replaceCharacters(String name) {
        StringBuilder clean = new StringBuilder();
        name.codePoints().forEach(codePoint -> {
            switch (Character.getType(codePoint)) {
                case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.LINE_SEPARATOR,
                        Character.PARAGRAPH_SEPARATOR -> { }
                default -> clean.appendCodePoint(REPLACED.indexOf(codePoint) >= 0 ? '_' : codePoint);
            }
        });
        return clean.toString();
    }

    private static String stripSpacesAndDots(String name) {
        int start = 0;
        int end = name.length();
        while (start < end && isSpaceOrDot(name.charAt(start))) {
            start++;
        }
        while (end > start && isSpaceOrDot(name.charAt(end - 1))) {
            end--;
        }
        return name.substring(start, end);
    }

    private static boolean isSpaceOrDot(char c) {
        return c == '.' || Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    /** Corta por puntos de código, para no partir un carácter por la mitad. */
    private static String truncate(String name) {
        return name.codePointCount(0, name.length()) <= MAX_LENGTH
                ? name : name.substring(0, name.offsetByCodePoints(0, MAX_LENGTH));
    }
}
