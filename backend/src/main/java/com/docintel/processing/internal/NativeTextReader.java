package com.docintel.processing.internal;

import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/** Extrae con PDFBox el texto nativo de una página, ordenado por posición y con finales de línea {@code "\n"}. */
public final class NativeTextReader implements PageTextReader {

    /**
     * Texto nativo de la página {@code pageNumber} (desde 1), tal cual sale de PDFBox salvo los finales de línea.
     *
     * @throws IOException si PDFBox no puede extraer el texto
     */
    @Override
    public String read(PDDocument document, int pageNumber) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(true);
        stripper.setLineSeparator("\n");
        stripper.setStartPage(pageNumber);
        stripper.setEndPage(pageNumber);
        return normalizeLineEndings(stripper.getText(document));
    }

    /** Convierte los {@code "\r\n"} y {@code "\r"} en {@code "\n"}. */
    public static String normalizeLineEndings(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }
}
