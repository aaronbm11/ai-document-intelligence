package com.docintel.processing.internal;

import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;

/** Lee el texto nativo de una página de un documento ya cargado. */
public interface PageTextReader {

    /**
     * @param pageNumber número de página, desde 1
     * @throws IOException si no se puede extraer el texto
     */
    String read(PDDocument document, int pageNumber) throws IOException;
}
