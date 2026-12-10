package com.docintel.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.InvoiceExtraction;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Formato de las etiquetas, con etiquetas pequeñas escritas a mano en {@code src/test/resources/evaluation/}. */
class LabelFormatTest {

    static String resource(String name) {
        try (InputStream in = LabelFormatTest.class.getClassLoader().getResourceAsStream("evaluation/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void etiquetaValidaCargada() {
        DatasetLabel label = DatasetReader.readLabel(resource("invoice-valid.json"));

        assertThat(label.id()).isEqualTo("inv-x");
        assertThat(label.extraction()).containsInstanceOf(InvoiceExtraction.class);
        InvoiceExtraction invoice = (InvoiceExtraction) label.extraction().orElseThrow();
        assertThat(invoice.total().value()).isEqualByComparingTo("181.50");
        assertThat(invoice.formatIssues()).isEmpty();
        assertThat(invoice.metadata()).isEmpty();
    }

    @Test
    void escribirYLeerDaLaMismaEtiqueta() {
        DatasetLabel label = DatasetReader.readLabel(resource("invoice-valid.json"));
        assertThat(DatasetReader.readLabel(DatasetReader.writeLabel(label))).isEqualTo(label);
    }

    // Spec: evaluation-dataset / Requirement: Contenido de la etiqueta / Scenario: Clave desconocida
    @Test
    void claveDesconocida() {
        assertThatThrownBy(() -> DatasetReader.readLabel(resource("invoice-unknown-key.json")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("notes");
    }

    // Spec: evaluation-dataset / Requirement: Valores de la etiqueta / Scenario: Importe como número JSON
    @Test
    void importeComoNumeroJson() {
        assertThatThrownBy(() -> DatasetReader.readLabel(resource("invoice-total-as-number.json")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("total");
    }

    // Spec: evaluation-dataset / Requirement: Coherencia interna de la etiqueta / Scenario: No soportado con extracción
    @Test
    void noSoportadoConExtraccion() {
        assertThatThrownBy(() -> DatasetReader.readLabel(resource("unsupported-with-extraction.json")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("uns-x");
    }

    // Spec: evaluation-dataset / Requirement: Coherencia interna de la etiqueta / Scenario: Decisión incoherente con los hallazgos
    @Test
    void decisionIncoherenteConLosHallazgos() {
        assertThatThrownBy(() -> DatasetReader.readLabel(resource("invoice-valid-with-finding.json")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DatasetReader.readLabel(resource("invoice-review-without-findings.json")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
