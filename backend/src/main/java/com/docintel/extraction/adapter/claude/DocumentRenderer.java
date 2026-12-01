package com.docintel.extraction.adapter.claude;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Construye el mensaje de usuario: un bloque {@code <document>} con una etiqueta {@code <page number="N">} por página,
 * en orden ascendente e incluidas las vacías. El texto va sin modificar salvo las secuencias {@code <page},
 * {@code </page}, {@code <document} y {@code </document} (sin distinguir mayúsculas), cuyo {@code <} se sustituye por
 * {@code ‹} (U+2039) para que el documento no pueda cerrar el bloque ni abrir una página falsa.
 */
final class DocumentRenderer {

    /** Carácter que sustituye al {@code <} de las etiquetas neutralizadas. */
    static final char NEUTRALIZED_LT = '‹';

    private static final Pattern TAG = Pattern.compile("<(?=/?(?:page|document))", Pattern.CASE_INSENSITIVE);

    private DocumentRenderer() {}

    static String render(Map<Integer, String> pageTexts) {
        StringBuilder message = new StringBuilder("<document>\n");
        new TreeMap<>(pageTexts).forEach((number, text) -> message
                .append("<page number=\"").append(number).append("\">\n")
                .append(neutralize(text))
                .append("\n</page>\n"));
        return message.append("</document>").toString();
    }

    static String neutralize(String text) {
        return TAG.matcher(text).replaceAll(String.valueOf(NEUTRALIZED_LT));
    }
}
