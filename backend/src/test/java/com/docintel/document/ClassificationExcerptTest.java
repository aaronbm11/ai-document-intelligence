package com.docintel.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessedPage;
import com.docintel.processing.ProcessingMetadata;
import com.docintel.processing.TextSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Extracto que se envía a clasificar y límites de su configuración. */
class ClassificationExcerptTest {

    private static final DocumentPipelineProperties DEFAULTS = DocumentPipelineProperties.defaults();

    private static ProcessedDocument document(ProcessedPage... pages) {
        List<Integer> ocrPages = new ArrayList<>();
        for (ProcessedPage page : pages) {
            if (page.ocrDpi() != null) {
                ocrPages.add(page.number());
            }
        }
        return new ProcessedDocument(List.of(pages), List.of(),
                new ProcessingMetadata("f.pdf", 100, pages.length, ocrPages, Duration.ZERO));
    }

    private static ProcessedDocument nativePage(String text) {
        return document(new ProcessedPage(1, text, TextSource.NATIVE, null));
    }

    // Spec: document-pipeline / Requirement: Extracto para la clasificación / Scenario: Página larga recortada
    @Test
    void paginaLargaRecortada() {
        Map<Integer, String> excerpt = ClassificationExcerpt.of(nativePage("A".repeat(4001)), DEFAULTS);

        assertThat(excerpt.get(1)).isEqualTo("A".repeat(4000));
    }

    // Spec: document-pipeline / Requirement: Extracto para la clasificación / Scenario: Corte sin partir un par sustituto
    @Test
    void corteSinPartirUnParSustituto() {
        Map<Integer, String> excerpt = ClassificationExcerpt.of(nativePage("A".repeat(3999) + "😀" + "B"), DEFAULTS);

        assertThat(excerpt.get(1)).isEqualTo("A".repeat(3999));
    }

    // Spec: document-pipeline / Requirement: Extracto para la clasificación / Scenario: Página exactamente en el límite
    @Test
    void paginaExactamenteEnElLimite() {
        String text = "A".repeat(4000);

        assertThat(ClassificationExcerpt.of(nativePage(text), DEFAULTS).get(1)).isEqualTo(text);
    }

    // Spec: document-pipeline / Requirement: Extracto para la clasificación
    @Test
    void soloPaginasConTextoConSuNumeroReal() {
        ProcessedDocument document = document(
                new ProcessedPage(1, "", TextSource.EMPTY, 300),
                new ProcessedPage(2, "OCR de la página 2", TextSource.OCR, 300),
                new ProcessedPage(3, "", TextSource.EMPTY, null),
                new ProcessedPage(4, "Texto de la página 4", TextSource.NATIVE, null),
                new ProcessedPage(5, "Texto de la página 5", TextSource.NATIVE, null));

        Map<Integer, String> excerpt = ClassificationExcerpt.of(document, DEFAULTS);

        assertThat(excerpt).containsExactly(Map.entry(2, "OCR de la página 2"), Map.entry(4, "Texto de la página 4"));
    }

    // Spec: document-pipeline / Requirement: Configuración del extracto / Scenario: Límites del extracto
    @ParameterizedTest
    @CsvSource({"1, 4000", "50, 4000", "2, 500", "2, 100000"})
    void limitesValidosDelExtracto(int maxPages, int maxChars) {
        DocumentPipelineProperties properties = new DocumentPipelineProperties(maxPages, maxChars);

        assertThat(properties.excerptMaxPages()).isEqualTo(maxPages);
        assertThat(properties.excerptMaxCharsPerPage()).isEqualTo(maxChars);
    }

    // Spec: document-pipeline / Requirement: Configuración del extracto / Scenario: Límites del extracto
    @ParameterizedTest
    @CsvSource({"0, 4000", "51, 4000", "2, 499", "2, 100001"})
    void limitesNoValidosDelExtracto(int maxPages, int maxChars) {
        assertThatThrownBy(() -> new DocumentPipelineProperties(maxPages, maxChars))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-pipeline / Requirement: Configuración del extracto
    @Test
    void valoresPorDefectoSinSpring() {
        assertThat(DEFAULTS.excerptMaxPages()).isEqualTo(2);
        assertThat(DEFAULTS.excerptMaxCharsPerPage()).isEqualTo(4000);
    }
}
