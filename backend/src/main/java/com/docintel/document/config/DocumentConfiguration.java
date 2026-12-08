package com.docintel.document.config;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentPipelineProperties;
import com.docintel.document.DocumentRepository;
import com.docintel.document.DocumentService;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.processing.PdfTextExtractor;
import java.time.Clock;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Beans del pipeline: configuración validada del extracto, el {@link DocumentPipeline} y el {@link DocumentService},
 * con el reloj del sistema en UTC y ids aleatorios.
 */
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

    @Bean
    DocumentService documentService(DocumentPipeline pipeline, DocumentRepository repository) {
        return new DocumentService(pipeline, repository, Clock.systemUTC(), UUID::randomUUID);
    }
}
