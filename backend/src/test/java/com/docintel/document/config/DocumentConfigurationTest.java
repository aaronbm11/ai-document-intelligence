package com.docintel.document.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentPipelineProperties;
import com.docintel.document.DocumentRepository;
import com.docintel.document.DocumentService;
import com.docintel.document.InMemoryDocumentRepository;
import com.docintel.extraction.adapter.claude.config.ClaudeConfiguration;
import com.docintel.processing.config.ProcessingConfiguration;
import com.docintel.review.InMemoryReviewRepository;
import com.docintel.review.ReviewRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Configuración de Spring del pipeline ({@code docintel.document.*}), sin clave y sin llamadas al LLM. */
class DocumentConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(
            ProcessingConfiguration.class, ClaudeConfiguration.class, DocumentConfiguration.class)
            .withBean(DocumentRepository.class, InMemoryDocumentRepository::new)
            .withBean(ReviewRepository.class, InMemoryReviewRepository::new);

    // Spec: document-pipeline / Requirement: Configuración del extracto / Scenario: Valores por defecto del extracto
    @Test
    void valoresPorDefectoDelExtracto() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            DocumentPipelineProperties properties = context.getBean(DocumentPipelineProperties.class);
            assertThat(properties.excerptMaxPages()).isEqualTo(2);
            assertThat(properties.excerptMaxCharsPerPage()).isEqualTo(4000);
            assertThat(context).hasSingleBean(DocumentPipeline.class);
            assertThat(context).hasSingleBean(DocumentService.class);
        });
    }

    // Spec: document-pipeline / Requirement: Configuración del extracto / Scenario: Valor del extracto no válido con Spring
    @Test
    void valorDelExtractoNoValidoConSpring() {
        runner.withPropertyValues("docintel.document.classification-excerpt.max-pages=0").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().isInstanceOf(IllegalArgumentException.class);
        });
    }

    // Spec: document-pipeline / Requirement: Configuración del extracto
    @Test
    void valoresDelExtractoSobrescritos() {
        runner.withPropertyValues("docintel.document.classification-excerpt.max-pages=3",
                        "docintel.document.classification-excerpt.max-chars-per-page=1000")
                .run(context -> {
                    DocumentPipelineProperties properties = context.getBean(DocumentPipelineProperties.class);
                    assertThat(properties.excerptMaxPages()).isEqualTo(3);
                    assertThat(properties.excerptMaxCharsPerPage()).isEqualTo(1000);
                });
    }
}
