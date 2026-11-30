package com.docintel.processing.internal;

import java.awt.image.BufferedImage;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;

/** Renderiza una página de un documento en gris para enviarla al OCR. */
public interface PageRenderer {

    /**
     * @param pageIndex índice de la página, desde 0
     * @param dpi DPI efectivo del renderizado
     */
    BufferedImage render(PDDocument document, int pageIndex, int dpi) throws IOException;
}
