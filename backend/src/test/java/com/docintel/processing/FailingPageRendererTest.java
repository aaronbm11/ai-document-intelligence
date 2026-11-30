package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

class FailingPageRendererTest {

    @Test
    void fallaEnLasPaginasConfiguradasYRenderizaElResto() throws IOException {
        FailingPageRenderer renderer = new FailingPageRenderer().failOn(1);

        try (PDDocument document = Loader.loadPDF(TestPdfs.blank(2))) {
            assertThatThrownBy(() -> renderer.render(document, 0, 150)).isInstanceOf(IOException.class);
            BufferedImage image = renderer.render(document, 1, 72);
            assertThat(image.getWidth()).isEqualTo(595);
            assertThat(image.getType()).isEqualTo(BufferedImage.TYPE_BYTE_GRAY);
        }
    }
}
