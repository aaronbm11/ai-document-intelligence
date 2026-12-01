package com.docintel.document.config;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentPipelineProperties;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.processing.PdfTextExtractor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Beans del pipeline: configuración validada del extracto y el {@link DocumentPipeline}. */
@Configuration
@EnableConfigurationProperties(DocumentConfigurationProperties.class)
public class DocumentConfiguration {

    @Bean
    DocumentPipelineProperties documentPipelineProperties(DocumentConfigurationProperties configuration) {
        return configuration.toProperties();
    }

    @Bean
    DocumentPipeline documentPipeline(PdfTextExtractor pdfTextExtractor, DocumentClassifier classifier,
            DocumentExtractor extractor, DocumentPipelineProperties properties) {
        return new DocumentPipeline(pdfTextExtractor, classifier, extractor, properties);
    }
}
