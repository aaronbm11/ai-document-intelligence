package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Entrada, tamaño y firma del fichero: comprobaciones previas a PDFBox. */
class PdfFileValidationTest {

    private static final int DEFAULT_MAX = 10_485_760;

    private final PdfTextExtractor extractor =
            new PdfTextExtractor(ProcessingProperties.defaults(), new FakeOcrEngine());

    // Spec: pdf-text-extraction / Requirement: Entrada del procesamiento / Scenario: Contenido nulo
    @Test
    void contenidoNuloEsUnErrorDeArgumento() {
        assertThatThrownBy(() -> extractor.process((byte[]) null, "factura.pdf"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> extractor.process((InputStream) null, "factura.pdf"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: pdf-text-extraction / Requirement: Resultado tipado del procesamiento / Scenario: Rechazo como resultado
    @Test
    void rechazoComoResultadoSinExcepcion() {
        byte[] content = new byte[104];
        content[0] = 'P';
        content[1] = 'K';
        content[2] = 3;
        content[3] = 4;

        assertThatCode(() -> extractor.process(content, "x.zip")).doesNotThrowAnyException();
        PdfProcessingOutcome outcome = extractor.process(content, "x.zip");

        assertThat(outcome).isInstanceOfSatisfying(PdfProcessingOutcome.Rejected.class, rejected -> {
            assertThat(rejected.code()).isEqualTo(RejectionCode.NOT_A_PDF);
            assertThat(rejected.message()).isNotBlank();
        });
    }

    // Spec: pdf-text-extraction / Requirement: Tamaño máximo del fichero / Scenario: Un byte por encima del máximo
    @Test
    void unBytePorEncimaDelMaximo() {
        byte[] content = pdfPrefixed(DEFAULT_MAX + 1);

        assertRejected(extractor.process(content, "f.pdf"), RejectionCode.TOO_LARGE);
        assertRejected(extractor.process(new ByteArrayInputStream(content), "f.pdf"), RejectionCode.TOO_LARGE);
    }

    // Spec: pdf-text-extraction / Requirement: Tamaño máximo del fichero / Scenario: Flujo grande leído solo hasta el límite
    @Test
    void flujoGrandeLeidoSoloHastaElLimite() {
        CountingInputStream stream = new CountingInputStream(pdfPrefixed(5_000));
        PdfTextExtractor small = new PdfTextExtractor(TestProperties.maxFileSize(1_024), new FakeOcrEngine());

        assertRejected(small.process(stream, "f.pdf"), RejectionCode.TOO_LARGE);
        assertThat(stream.bytesRead).isLessThanOrEqualTo(1_025);
        assertThat(stream.closed).isFalse();
    }

    // Spec: pdf-text-extraction / Requirement: Firma PDF obligatoria / Scenario: Fichero ZIP con extensión pdf
    @Test
    void ficheroZipConExtensionPdf() {
        byte[] content = "PK\u0003\u0004contenido de un zip".getBytes(StandardCharsets.ISO_8859_1);

        assertRejected(extractor.process(content, "factura.pdf"), RejectionCode.NOT_A_PDF);
    }

    // Spec: pdf-text-extraction / Requirement: Firma PDF obligatoria / Scenario: Fichero vacío
    @Test
    void ficheroVacio() {
        assertRejected(extractor.process(new byte[0], "f.pdf"), RejectionCode.NOT_A_PDF);
        assertRejected(extractor.process(new ByteArrayInputStream(new byte[0]), "f.pdf"), RejectionCode.NOT_A_PDF);
    }

    // Spec: pdf-text-extraction / Requirement: Firma PDF obligatoria / Scenario: Firma incompleta
    @Test
    void firmaIncompleta() {
        assertRejected(extractor.process("%PDF".getBytes(StandardCharsets.US_ASCII), "f.pdf"),
                RejectionCode.NOT_A_PDF);
    }

    // Spec: pdf-text-extraction / Requirement: Firma PDF obligatoria / Scenario: Firma precedida de espacio
    @Test
    void firmaPrecedidaDeEspacio() {
        byte[] pdf = TestPdfs.nativeText("Factura F-2026/001");
        byte[] content = new byte[pdf.length + 1];
        content[0] = ' ';
        System.arraycopy(pdf, 0, content, 1, pdf.length);

        assertRejected(extractor.process(content, "f.pdf"), RejectionCode.NOT_A_PDF);
    }

    static void assertRejected(PdfProcessingOutcome outcome, RejectionCode code) {
        assertThat(outcome).isInstanceOfSatisfying(PdfProcessingOutcome.Rejected.class, rejected -> {
            assertThat(rejected.code()).isEqualTo(code);
            assertThat(rejected.message()).isNotBlank();
        });
    }

    /** Contenido de {@code size} bytes que empieza por {@code %PDF-1.7\n} y sigue con bytes 0x00. */
    static byte[] pdfPrefixed(int size) {
        byte[] content = new byte[size];
        byte[] header = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        Arrays.fill(content, (byte) 0);
        System.arraycopy(header, 0, content, 0, header.length);
        return content;
    }

    /** Flujo que cuenta los bytes leídos y registra si se ha cerrado. */
    static final class CountingInputStream extends InputStream {
        private final ByteArrayInputStream delegate;
        long bytesRead;
        boolean closed;

        CountingInputStream(byte[] content) {
            this.delegate = new ByteArrayInputStream(content);
        }

        @Override
        public int read() {
            int value = delegate.read();
            if (value >= 0) {
                bytesRead++;
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            int count = delegate.read(buffer, offset, length);
            if (count > 0) {
                bytesRead += count;
            }
            return count;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            delegate.close();
        }
    }
}
