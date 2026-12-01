package com.docintel.extraction.adapter.claude.config;

import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.adapter.claude.ClaudeDocumentExtractor;
import com.docintel.extraction.adapter.claude.ClaudeProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Beans del adaptador de Claude: configuración validada y el {@link DocumentExtractor}. Sin clave, el extractor se
 * registra igualmente (falla con {@code NOT_CONFIGURED} al usarlo) y se avisa al arrancar. Spring cierra el extractor,
 * y con él el cliente del SDK, al parar el contexto.
 */
@Configuration
@EnableConfigurationProperties(ClaudeConfigurationProperties.class)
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
}
