package com.docintel.processing.config;

import com.docintel.processing.OcrEngine;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import com.docintel.processing.ocr.TesseractCliOcrEngine;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Beans del procesamiento de PDF: configuración validada, OCR con Tesseract CLI y extractor de texto. */
@Configuration
@EnableConfigurationProperties(ProcessingConfigurationProperties.class)
public class ProcessingConfiguration {

    @Bean
    ProcessingProperties processingProperties(ProcessingConfigurationProperties configuration) {
        return configuration.toProperties();
    }

    @Bean
    OcrEngine ocrEngine(ProcessingProperties properties) {
        return new TesseractCliOcrEngine(properties, System.getenv());
    }

    @Bean
    PdfTextExtractor pdfTextExtractor(ProcessingProperties properties, OcrEngine ocrEngine) {
        return new PdfTextExtractor(properties, ocrEngine);
    }
}
