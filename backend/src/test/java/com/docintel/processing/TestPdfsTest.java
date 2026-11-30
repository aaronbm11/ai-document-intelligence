package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** Comprueba que los PDF generados para los tests son los que dicen ser. */
class TestPdfsTest {

    @Test
    void textoNativoDeVariasPaginas() throws IOException {
        try (PDDocument document = Loader.loadPDF(TestPdfs.nativeText("uno", "dos", "tres"))) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);
            assertThat(new PDFTextStripper().getText(document)).contains("uno", "dos", "tres");
            assertSize(document, 0, TestPdfs.A4);
        }
    }

    @Test
    void paginasEnBlancoYSinPaginas() throws IOException {
        try (PDDocument document = Loader.loadPDF(TestPdfs.blank(4))) {
            assertThat(document.getNumberOfPages()).isEqualTo(4);
            assertThat(new PDFTextStripper().getText(document)).isBlank();
        }
        try (PDDocument document = Loader.loadPDF(TestPdfs.noPages())) {
            assertThat(document.getNumberOfPages()).isZero();
        }
    }

    @Test
    void paginasConImagenDeTamanoArbitrario() throws IOException {
        byte[] pdf = TestPdfs.builder()
                .scannedPage("TOTAL 181,50")
                .scannedPage("TOTAL 181,50", TestPdfs.A1)
                .scannedPage("TOTAL 181,50", TestPdfs.MAX_PDF_PAGE)
                .nativeWithImagePage("Pág. 1", "TOTAL 181,50")
                .build();

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(4);
            assertSize(document, 0, TestPdfs.A4);
            assertSize(document, 1, TestPdfs.A1);
            assertSize(document, 2, TestPdfs.MAX_PDF_PAGE);
            assertSize(document, 3, TestPdfs.A4);
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            assertThat(stripper.getText(document)).isBlank();
            stripper.setStartPage(4);
            stripper.setEndPage(4);
            assertThat(stripper.getText(document)).contains("Pág. 1");
            assertThat(document.getPage(0).getResources().getXObjectNames()).hasSize(1);
        }
    }

    @Test
    void cifradoConYSinContrasenaDeUsuario() throws IOException {
        byte[] withUser = TestPdfs.builder().nativePage("Factura").buildEncrypted("secreta", "propietario");
        byte[] ownerOnly = TestPdfs.builder().nativePage("Factura").buildEncrypted("", "propietario");

        assertThatThrownBy(() -> Loader.loadPDF(withUser)).isInstanceOf(InvalidPasswordException.class);
        try (PDDocument document = Loader.loadPDF(withUser, "secreta")) {
            assertThat(document.isEncrypted()).isTrue();
        }
        try (PDDocument document = Loader.loadPDF(ownerOnly)) {
            assertThat(document.isEncrypted()).isTrue();
            assertThat(document.getNumberOfPages()).isEqualTo(1);
        }
    }

    private static void assertSize(PDDocument document, int index, PDRectangle expected) {
        PDRectangle box = document.getPage(index).getCropBox();
        assertThat(box.getWidth()).isEqualTo(expected.getWidth());
        assertThat(box.getHeight()).isEqualTo(expected.getHeight());
    }
}
