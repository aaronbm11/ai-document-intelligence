package com.docintel.processing;

import com.docintel.processing.internal.PageRenderer;
import com.docintel.processing.internal.PdfBoxPageRenderer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * Renderizador sustituto para los tests: lanza {@link IOException} en las páginas configuradas (números desde 1) y
 * delega en {@link PdfBoxPageRenderer} en el resto.
 */
final class FailingPageRenderer implements PageRenderer {

    private final PageRenderer delegate = new PdfBoxPageRenderer();
    private final Set<Integer> failingPages = new HashSet<>();

    FailingPageRenderer failOn(int pageNumber) {
        failingPages.add(pageNumber);
        return this;
    }

    @Override
    public BufferedImage render(PDDocument document, int pageIndex, int dpi) throws IOException {
        if (failingPages.contains(pageIndex + 1)) {
            throw new IOException("fallo simulado al renderizar la página " + (pageIndex + 1));
        }
        return delegate.render(document, pageIndex, dpi);
    }
}
