package com.docintel;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.OcrResult;
import com.docintel.processing.PdfProcessingOutcome;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TextSource;
import com.docintel.processing.WarningCode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * PDF de la prueba de humo ({@code scripts/smoke/}), generados una vez con {@code TestPdfs} y subidos al repositorio.
 * Se compara el texto extraído, no los bytes, porque PDFBox puede cambiar los bytes entre versiones.
 */
class SmokePdfsTest {

    private static final Path SMOKE = Path.of("../scripts/smoke");

    private static ProcessedDocument process(String file) throws IOException {
        FakeOcrEngine ocr = new FakeOcrEngine().byDefault(OcrResult.success(""));
        PdfProcessingOutcome outcome = new PdfTextExtractor(ProcessingProperties.defaults(), ocr)
                .process(Files.readAllBytes(SMOKE.resolve(file)), file);
        assertThat(outcome).as(file).isInstanceOf(PdfProcessingOutcome.Processed.class);
        return ((PdfProcessingOutcome.Processed) outcome).document();
    }

    // Spec: local-deployment / Requirement: Prueba de humo sin LLM real / Scenario: PDF de la prueba de humo
    @Test
    void pdfDeLaPruebaDeHumo() throws IOException {
        ProcessedDocument invoice = process("factura.pdf");
        ProcessedDocument blank = process("blanco.pdf");

        assertThat(invoice.pages()).hasSize(1);
        assertThat(invoice.pages().getFirst().source()).isEqualTo(TextSource.NATIVE);
        assertThat(invoice.pages().getFirst().text()).contains("FACTURA Nº F-2026/001");
        assertThat(blank.pages()).hasSize(1);
        assertThat(blank.pages().getFirst().source()).isEqualTo(TextSource.EMPTY);
        assertThat(blank.warnings()).anySatisfy(warning ->
                assertThat(warning.code()).isEqualTo(WarningCode.NO_TEXT_IN_DOCUMENT));
    }
}
