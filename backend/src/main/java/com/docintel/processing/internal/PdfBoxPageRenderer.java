package com.docintel.processing.internal;

import java.awt.image.BufferedImage;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/** Renderizador de producción: {@link PDFRenderer} en escala de grises. */
public final class PdfBoxPageRenderer implements PageRenderer {

    @Override
    public BufferedImage render(PDDocument document, int pageIndex, int dpi) throws IOException {
        return new PDFRenderer(document).renderImageWithDPI(pageIndex, dpi, ImageType.GRAY);
    }
}
