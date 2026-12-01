package com.docintel.document;

import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.OcrResult;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.TestPdfs;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Datos comunes de los tests del pipeline y de la API: «el pipeline de prueba» (procesado real con un OCR falso que
 * responde {@code UNAVAILABLE}), «el PDF de la factura» y los metadatos de clasificación y de extracción de las specs.
 * Ningún test llama a un LLM real.
 */
public final class PipelineFixtures {

    /** «Los metadatos de clasificación». */
    public static final ExtractionMetadata CLASSIFICATION_METADATA = new ExtractionMetadata("anthropic",
            "claude-haiku-5-5", "classification/v1", 1000, 50, 800, new BigDecimal("0.000125"));
    /** «Los metadatos de extracción». */
    public static final ExtractionMetadata EXTRACTION_METADATA = new ExtractionMetadata("anthropic",
            "claude-opus-5-5", "invoice/v1", 1200, 350, 2300, new BigDecimal("0.0118"));
    /** Motivo de la factura en los escenarios. */
    public static final String INVOICE_REASON = "Contiene 'FACTURA Nº F-2026/001'";

    private PipelineFixtures() {}

    /** OCR falso que responde {@code UNAVAILABLE} en todas las páginas. */
    public static FakeOcrEngine unavailableOcr() {
        return new FakeOcrEngine().byDefault(OcrResult.unavailable("OCR falso no disponible"));
    }

    /** «El pipeline de prueba» con el clasificador y el extractor dados. */
    public static DocumentPipeline pipeline(DocumentClassifier classifier, DocumentExtractor extractor) {
        return new DocumentPipeline(new PdfTextExtractor(ProcessingProperties.defaults(), unavailableOcr()),
                classifier, extractor, DocumentPipelineProperties.defaults());
    }

    /** «El PDF de la factura»: 1 página con las líneas de {@code fixtures/raw/invoice-f-2026-001.page1.txt}. */
    public static byte[] invoicePdf() {
        return TestPdfs.nativeText(fixtureText(RawFixtures.INVOICE_F_2026_001));
    }

    /** PDF de 1 página con las líneas de {@code fixtures/raw/delivery-note-alb-0457.page1.txt}. */
    public static byte[] deliveryNotePdf() {
        return TestPdfs.nativeText(fixtureText(RawFixtures.DELIVERY_NOTE_ALB_0457));
    }

    /** Texto de la página 1 de una fixture, sin el salto de línea final. */
    public static String fixtureText(String fixture) {
        return RawFixtures.pages(fixture).get(1).stripTrailing();
    }

    /** Bytes {@code "PK\u0003\u0004"} seguidos de 100 bytes {@code 0x00}. */
    public static byte[] zipLikeBytes() {
        byte[] prefix = "PK\u0003\u0004".getBytes(StandardCharsets.ISO_8859_1);
        return Arrays.copyOf(prefix, prefix.length + 100);
    }
}
