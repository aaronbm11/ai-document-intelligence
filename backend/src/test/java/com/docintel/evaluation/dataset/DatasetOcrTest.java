package com.docintel.evaluation.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.evaluation.Dataset;
import com.docintel.evaluation.DatasetReader;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TextSource;
import com.docintel.processing.ocr.TesseractCliOcrEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** OCR real de los escaneados del dataset: solo con el perfil Maven {@code ocr} ({@code ./mvnw -Pocr verify}). */
@Tag("ocr")
class DatasetOcrTest {

    // Spec: evaluation-dataset / Requirement: Texto de los PDF del dataset / Scenario: Escaneados legibles por el OCR
    @Test
    void escaneadosLegiblesPorElOcr() {
        ProcessingProperties properties = ProcessingProperties.defaults();
        PdfTextExtractor extractor =
                new PdfTextExtractor(properties, new TesseractCliOcrEngine(properties, System.getenv()));
        Dataset dataset = DatasetReader.read(DatasetV1Test.DATASET);

        for (String id : DatasetV1Test.SCANNED) {
            ProcessedDocument processed = DatasetV1Test.process(extractor,
                    DatasetV1Test.bytes(dataset.document(id).orElseThrow().pdf()));
            assertThat(processed.pages()).as(id).allMatch(page -> page.source() == TextSource.OCR);
        }
        String number = ((InvoiceExtraction) dataset.document("inv-10").orElseThrow().label().extraction()
                .orElseThrow()).number().value();
        ProcessedDocument invoice = DatasetV1Test.process(extractor,
                DatasetV1Test.bytes(dataset.document("inv-10").orElseThrow().pdf()));
        assertThat(String.join("\n", invoice.pageTexts().values())).contains(number);
    }
}
