package com.docintel.processing;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Documento procesado: una página por cada página del PDF (numeradas desde 1 y en orden), avisos y metadatos. */
public record ProcessedDocument(
        List<ProcessedPage> pages, List<ProcessingWarning> warnings, ProcessingMetadata metadata) {

    public ProcessedDocument {
        if (pages == null || pages.isEmpty()) {
            throw new IllegalArgumentException("pages no puede ser nulo ni estar vacío");
        }
        if (warnings == null) {
            throw new IllegalArgumentException("warnings no puede ser nulo");
        }
        if (metadata == null) {
            throw new IllegalArgumentException("metadata no puede ser nulo");
        }
        pages = List.copyOf(pages);
        warnings = List.copyOf(warnings);
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).number() != i + 1) {
                throw new IllegalArgumentException(
                        "las páginas deben ir numeradas desde 1 y en orden; posición " + (i + 1) + ": "
                                + pages.get(i).number());
            }
        }
        if (metadata.pageCount() != pages.size()) {
            throw new IllegalArgumentException("metadata.pageCount (" + metadata.pageCount()
                    + ") no coincide con el número de páginas (" + pages.size() + ")");
        }
    }

    /**
     * Texto por página: mapa inmutable de número de página a texto no nulo, con iteración en orden de página. Es la
     * entrada que espera {@code DocumentExtractor}.
     */
    public Map<Integer, String> pageTexts() {
        Map<Integer, String> texts = new LinkedHashMap<>();
        for (ProcessedPage page : pages) {
            texts.put(page.number(), page.text());
        }
        return Collections.unmodifiableMap(texts);
    }
}
