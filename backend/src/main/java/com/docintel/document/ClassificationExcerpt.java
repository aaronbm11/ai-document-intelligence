package com.docintel.document;

import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessedPage;
import com.docintel.processing.TextSource;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Extracto que se envía a clasificar: las primeras {@code excerptMaxPages} páginas con texto (origen {@code NATIVE} u
 * {@code OCR}), con su número real y en orden, cada una cortada a {@code excerptMaxCharsPerPage} unidades UTF-16 sin
 * partir un par sustituto. La extracción y la validación reciben siempre el texto completo, no este extracto.
 */
public final class ClassificationExcerpt {

    private ClassificationExcerpt() {}

    /**
     * Construye el extracto.
     *
     * @return mapa inmutable de número de página a texto, en orden de página; vacío si ninguna página tiene texto
     */
    public static Map<Integer, String> of(ProcessedDocument document, DocumentPipelineProperties properties) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(properties, "properties");
        Map<Integer, String> excerpt = new LinkedHashMap<>();
        for (ProcessedPage page : document.pages()) {
            if (excerpt.size() == properties.excerptMaxPages()) {
                break;
            }
            if (page.source() == TextSource.NATIVE || page.source() == TextSource.OCR) {
                excerpt.put(page.number(), cut(page.text(), properties.excerptMaxCharsPerPage()));
            }
        }
        return Collections.unmodifiableMap(excerpt);
    }

    /** Corta a {@code maxChars} unidades UTF-16; si el corte cae dentro de un par sustituto, deja fuera el par. */
    static String cut(String text, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        int end = maxChars;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end);
    }
}
