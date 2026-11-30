package com.docintel.processing.ocr;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.processing.PdfProcessingOutcome;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessedPage;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TestPdfs;
import com.docintel.processing.TextSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Integración con Tesseract real: solo con el perfil Maven {@code ocr} ({@code ./mvnw -Pocr verify}). */
@Tag("ocr")
class TesseractRealOcrTest {

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Tesseract real reconoce una página escaneada
    @Test
    void tesseractRealReconoceUnaPaginaEscaneada() {
        TesseractAvailability.check("tesseract");
        ProcessingProperties properties = ProcessingProperties.defaults();
        PdfTextExtractor extractor =
                new PdfTextExtractor(properties, new TesseractCliOcrEngine(properties, System.getenv()));

        PdfProcessingOutcome outcome =
                extractor.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "escaneo.pdf");

        assertThat(outcome).isInstanceOf(PdfProcessingOutcome.Processed.class);
        ProcessedPage page = ((PdfProcessingOutcome.Processed) outcome).document().pages().get(0);
        assertThat(page.source()).isEqualTo(TextSource.OCR);
        assertThat(page.text()).contains("181,50");
    }
}
