package com.docintel.extraction.adapter.claude.config;

import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentExtractorFactory;
import com.docintel.extraction.adapter.claude.ClaudeClassificationProperties;
import com.docintel.extraction.adapter.claude.ClaudeDocumentClassifier;
import com.docintel.extraction.adapter.claude.ClaudeDocumentExtractor;
import com.docintel.extraction.adapter.claude.ClaudeDocumentExtractorFactory;
import com.docintel.extraction.adapter.claude.ClaudeProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Beans del adaptador de Claude: configuración validada, el {@link DocumentExtractor}, el {@link DocumentClassifier} y la
 * {@link DocumentExtractorFactory} (un extractor por modelo, para la evaluación). Sin clave, se registran igualmente
 * (fallan con {@code NOT_CONFIGURED} al usarlos) y se avisa al arrancar. Spring los cierra, y con ellos sus clientes del
 * SDK, al parar el contexto. La fábrica no crea ningún cliente hasta que se le pide un extractor.
 */
@Configuration
@EnableConfigurationProperties({ClaudeConfigurationProperties.class, ClaudeClassificationConfigurationProperties.class})
public class ClaudeConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(ClaudeConfiguration.class);

    @Bean
    ClaudeProperties claudeProperties(ClaudeConfigurationProperties configuration) {
        return configuration.toProperties();
    }

    @Bean(destroyMethod = "close")
    DocumentExtractor documentExtractor(ClaudeProperties properties) {
        if (!properties.hasApiKey()) {
            LOG.warn("ANTHROPIC_API_KEY no está definida: el extractor de Claude queda sin configurar y cada"
                    + " extracción fallará con NOT_CONFIGURED");
        }
        return new ClaudeDocumentExtractor(properties);
    }

    @Bean(destroyMethod = "close")
    DocumentExtractorFactory documentExtractorFactory(ClaudeProperties properties) {
        return new ClaudeDocumentExtractorFactory(properties);
    }

    @Bean
    ClaudeClassificationProperties claudeClassificationProperties(
            ClaudeClassificationConfigurationProperties configuration) {
        return configuration.toProperties();
    }

    @Bean(destroyMethod = "close")
    DocumentClassifier documentClassifier(ClaudeProperties properties, ClaudeClassificationProperties classification) {
        if (!properties.hasApiKey()) {
            LOG.warn("ANTHROPIC_API_KEY no está definida: el clasificador de Claude queda sin configurar y cada"
                    + " clasificación fallará con NOT_CONFIGURED");
        }
        return new ClaudeDocumentClassifier(properties, classification);
    }
}
