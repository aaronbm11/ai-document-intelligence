package com.docintel.processing;

import static com.docintel.processing.PdfFileValidationTest.assertRejected;
import static com.docintel.processing.PdfFileValidationTest.pdfPrefixed;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.processing.internal.NativeTextReader;
import com.docintel.processing.internal.PageTextReader;
import com.docintel.processing.internal.PdfBoxPageRenderer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Apertura con PDFBox (cifrado, legibilidad), número de páginas y orden de las comprobaciones. */
class PdfOpeningTest {

    private final FakeOcrEngine ocr = new FakeOcrEngine();
    private final PdfTextExtractor extractor = new PdfTextExtractor(ProcessingProperties.defaults(), ocr);

    // Spec: pdf-text-extraction / Requirement: Tamaño máximo del fichero / Scenario: Exactamente el máximo
    @Test
    void exactamenteElMaximoNoSeRechazaPorTamano() {
        byte[] content = pdfPrefixed(10_485_760);

        PdfProcessingOutcome outcome = extractor.process(content, "f.pdf");

        assertRejected(outcome, RejectionCode.UNREADABLE);
    }

    // Spec: pdf-text-extraction / Requirement: PDF que exigen contraseña / Scenario: Contraseña de usuario
    @Test
    void contrasenaDeUsuario() {
        byte[] pdf = TestPdfs.builder().nativePage("Factura F-2026/001").buildEncrypted("secreta", "propietario");

        assertRejected(extractor.process(pdf, "f.pdf"), RejectionCode.ENCRYPTED);
    }

    // Spec: pdf-text-extraction / Requirement: PDF ilegible / Scenario: PDF truncado
    @Test
    void pdfTruncado() {
        byte[] content = Arrays.copyOf(TestPdfs.nativeText("Factura F-2026/001"), 64);

        assertRejected(extractor.process(content, "f.pdf"), RejectionCode.UNREADABLE);
    }

    // Spec: pdf-text-extraction / Requirement: PDF ilegible / Scenario: Cabecera seguida de basura
    @Test
    void cabeceraSeguidaDeBasura() {
        byte[] header = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        byte[] content = Arrays.copyOf(header, header.length + 1_000);

        assertRejected(extractor.process(content, "f.pdf"), RejectionCode.UNREADABLE);
    }

    // Spec: pdf-text-extraction / Requirement: Número de páginas / Scenario: Cero páginas
    @Test
    void ceroPaginas() {
        assertRejected(extractor.process(TestPdfs.noPages(), "f.pdf"), RejectionCode.NO_PAGES);
    }

    // Spec: pdf-text-extraction / Requirement: Número de páginas / Scenario: Una página por encima del máximo
    @Test
    void unaPaginaPorEncimaDelMaximo() {
        assertRejected(extractor.process(TestPdfs.blank(51), "f.pdf"), RejectionCode.TOO_MANY_PAGES);
        assertThat(ocr.requests()).isEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Orden de las comprobaciones / Scenario: Grande y además no PDF
    @Test
    void grandeYAdemasNoPdf() {
        byte[] content = new byte[11_000_000];
        content[0] = 'P';
        content[1] = 'K';

        assertRejected(extractor.process(content, "f.pdf"), RejectionCode.TOO_LARGE);
    }

    // Spec: pdf-text-extraction / Requirement: Orden de las comprobaciones / Scenario: Cifrado y además con demasiadas páginas
    @Test
    void cifradoYAdemasConDemasiadasPaginas() {
        TestPdfs.Builder builder = TestPdfs.builder();
        for (int i = 0; i < 51; i++) {
            builder.blankPage();
        }
        byte[] pdf = builder.buildEncrypted("secreta", "propietario");

        assertRejected(extractor.process(pdf, "f.pdf"), RejectionCode.ENCRYPTED);
        assertThat(ocr.requests()).isEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: PDF ilegible
    @Test
    void textoNativoNoExtraibleEsIlegibleYNoLlegaAlOcr() {
        NativeTextReader nativeReader = new NativeTextReader();
        PageTextReader failingOnPage2 = (document, pageNumber) -> {
            if (pageNumber == 2) {
                throw new IOException("fallo simulado al extraer el texto de la página 2");
            }
            return nativeReader.read(document, pageNumber);
        };
        PdfTextExtractor withFailingReader = new PdfTextExtractor(
                ProcessingProperties.defaults(), ocr, new PdfBoxPageRenderer(), failingOnPage2);
        byte[] pdf = TestPdfs.builder()
                .scannedPage("Factura F-2026/001")
                .nativePage("TOTAL 181,50")
                .scannedPage("Gracias por su confianza")
                .build();

        assertRejected(withFailingReader.process(pdf, "f.pdf"), RejectionCode.UNREADABLE);
        assertThat(ocr.requests()).isEmpty();
    }
}
