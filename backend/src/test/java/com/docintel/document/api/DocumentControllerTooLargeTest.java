package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentService;
import com.docintel.processing.ProcessingProperties;
import com.docintel.review.ReviewService;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * «La API de prueba» con el procesado configurado con {@code max-file-size} de 1 024 bytes. MockMvc no aplica los
 * límites de multipart, así que el fichero llega al procesado, que lo rechaza con {@code TOO_LARGE}.
 */
@WebMvcTest(DocumentController.class)
class DocumentControllerTooLargeTest {

    @TestConfiguration
    static class SmallLimitConfiguration {

        @Bean
        PipelineFakes pipelineFakes() {
            return new PipelineFakes();
        }

        @Bean
        ProcessingProperties processingProperties() {
            ProcessingProperties d = ProcessingProperties.defaults();
            return new ProcessingProperties(1024, d.maxPages(), d.minNativeChars(), d.dpi(), d.maxImagePixels(),
                    d.language(), d.tesseractPath(), d.timeout(), d.workDir());
        }

        @Bean
        DocumentService documentService(PipelineFakes fakes, ProcessingProperties processing) {
            return fakes.service(processing);
        }

        @Bean
        ReviewService reviewService(PipelineFakes fakes) {
            return fakes.reviewService();
        }
    }

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private PipelineFakes fakes;

    // Spec: document-api / Requirement: Fichero demasiado grande / Scenario: Rechazo TOO_LARGE del procesado
    @Test
    void rechazoTooLargeDelProcesado() {
        byte[] content = Arrays.copyOf("%PDF-".getBytes(StandardCharsets.US_ASCII), 1025);

        MvcTestResult result = mvc.post().uri(DocumentControllerTest.URI_PATH).multipart()
                .file(DocumentControllerTest.file(content, "grande.pdf")).exchange();

        JsonNode problem = DocumentControllerTest.assertProblem(result, 413, "file-too-large");
        assertThat(problem.get("code").stringValue()).isEqualTo("TOO_LARGE");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }

    // Spec: document-api / Requirement: Problem Details en inglés / Scenario: Fichero demasiado grande en inglés
    @Test
    void ficheroDemasiadoGrandeEnIngles() {
        byte[] content = Arrays.copyOf("%PDF-".getBytes(StandardCharsets.US_ASCII), 1025);

        MvcTestResult result = mvc.post().uri(DocumentControllerTest.URI_PATH).multipart()
                .file(DocumentControllerTest.file(content, "grande.pdf"))
                .header("Accept-Language", "en").exchange();

        JsonNode problem = DocumentControllerTest.assertProblemEn(result, 413, "file-too-large",
                DocumentControllerTest.URI_PATH);
        assertThat(problem.get("code").stringValue()).isEqualTo("TOO_LARGE");
        assertThat(problem.get("title").stringValue()).isEqualTo("File too large");
        assertThat(problem.get("detail").stringValue()).isEqualTo("The file exceeds the maximum allowed size.");
        assertThat(fakes.classifier().invocationCount()).isZero();
    }
}
