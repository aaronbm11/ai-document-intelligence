package com.docintel.processing.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.processing.OcrEngine;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProcessingConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(ProcessingConfiguration.class);

    // Spec: pdf-text-extraction / Requirement: Configuración del procesamiento / Scenario: Valores por defecto
    @Test
    void valoresPorDefecto() {
        runner.run(context -> {
            ProcessingProperties properties = context.getBean(ProcessingProperties.class);
            assertThat(properties.maxFileSizeBytes()).isEqualTo(10_485_760L);
            assertThat(properties.maxPages()).isEqualTo(50);
            assertThat(properties.minNativeChars()).isEqualTo(10);
            assertThat(properties.dpi()).isEqualTo(300);
            assertThat(properties.maxImagePixels()).isEqualTo(40_000_000L);
            assertThat(properties.language()).isEqualTo("spa");
            assertThat(properties.tesseractPath()).isEqualTo("tesseract");
            assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(60));
            assertThat(properties.workDir()).isEqualTo(Path.of(System.getProperty("java.io.tmpdir")));
            assertThat(context).hasSingleBean(PdfTextExtractor.class).hasSingleBean(OcrEngine.class);
        });
    }

    // Spec: pdf-text-extraction / Requirement: Configuración del procesamiento / Scenario: Valores sobrescritos
    @Test
    void valoresSobrescritos() {
        runner.withPropertyValues(
                        "docintel.processing.max-pages=5",
                        "docintel.processing.max-file-size=100MB",
                        "docintel.processing.ocr.language=spa+eng")
                .run(context -> {
                    ProcessingProperties properties = context.getBean(ProcessingProperties.class);
                    assertThat(properties.maxPages()).isEqualTo(5);
                    assertThat(properties.maxFileSizeBytes()).isEqualTo(104_857_600L);
                    assertThat(properties.language()).isEqualTo("spa+eng");
                });
    }

    // Spec: pdf-text-extraction / Requirement: Configuración del procesamiento / Scenario: Valor no válido con Spring
    @Test
    void valorNoValidoConSpring() {
        runner.withPropertyValues("docintel.processing.max-pages=0").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().isInstanceOf(IllegalArgumentException.class);
        });
    }
}
