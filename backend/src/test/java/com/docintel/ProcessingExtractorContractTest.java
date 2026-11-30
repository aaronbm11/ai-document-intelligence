package com.docintel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentType;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.OcrResult;
import com.docintel.processing.PdfProcessingOutcome;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TestPdfs;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** El texto por página de un documento procesado cumple el contrato de {@link DocumentExtractor}. */
class ProcessingExtractorContractTest {

    private final PdfTextExtractor extractor = new PdfTextExtractor(
            ProcessingProperties.defaults(), new FakeOcrEngine().byDefault(OcrResult.unavailable("no instalado")));

    // Spec: pdf-text-extraction / Requirement: Compatibilidad con el contrato del extractor / Scenario: El mapa pasa las precondiciones del extractor
    @Test
    void elMapaPasaLasPrecondicionesDelExtractor() {
        Map<Integer, String> pageTexts = pageTexts(extractor.process(TestPdfs.threePagesWithScannedSecond(), "f.pdf"));

        assertThatCode(() -> DocumentExtractor.checkRequest(DocumentType.INVOICE, pageTexts))
                .doesNotThrowAnyException();
    }

    // Spec: pdf-text-extraction / Requirement: Compatibilidad con el contrato del extractor / Scenario: Todas las páginas vacías pasan las precondiciones
    @Test
    void todasLasPaginasVaciasPasanLasPrecondiciones() {
        Map<Integer, String> pageTexts = pageTexts(extractor.process(TestPdfs.blank(2), "f.pdf"));

        assertThat(pageTexts).containsExactly(Map.entry(1, ""), Map.entry(2, ""));
        assertThatCode(() -> DocumentExtractor.checkRequest(DocumentType.INVOICE, pageTexts))
                .doesNotThrowAnyException();
    }

    private static Map<Integer, String> pageTexts(PdfProcessingOutcome outcome) {
        assertThat(outcome).isInstanceOf(PdfProcessingOutcome.Processed.class);
        return ((PdfProcessingOutcome.Processed) outcome).document().pageTexts();
    }
}
