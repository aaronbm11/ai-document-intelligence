package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ExtractedFieldTest {

    // Spec: extraction-schema / Requirement: Forma de un campo extraído / Scenario: Campo presente con evidencia
    @Test
    void campoPresenteConEvidencia() {
        ExtractedField<String> field = new ExtractedField<>("F-2026/001", 1, "Factura nº F-2026/001");

        assertThat(field.value()).isEqualTo("F-2026/001");
        assertThat(field.page()).isEqualTo(1);
        assertThat(field.quote()).isEqualTo("Factura nº F-2026/001");
        assertThat(field.isPresent()).isTrue();
    }

    // Spec: extraction-schema / Requirement: Forma de un campo extraído / Scenario: Campo ausente
    @Test
    void campoAusente() {
        ExtractedField<LocalDate> dueDate = ExtractedField.absent();

        assertThat(dueDate.value()).isNull();
        assertThat(dueDate.page()).isNull();
        assertThat(dueDate.quote()).isNull();
        assertThat(dueDate.isPresent()).isFalse();
        assertThat(dueDate).isEqualTo(new ExtractedField<LocalDate>(null, null, null));
    }

    // Spec: extraction-schema / Requirement: Forma de un campo extraído / Scenario: Valor nulo con evidencia rechazado
    @Test
    void valorNuloConEvidenciaSeRechaza() {
        assertThatThrownBy(() -> new ExtractedField<String>(null, 2, "Vencimiento:"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Forma de un campo extraído / Scenario: Página no positiva rechazada
    @Test
    void paginaNoPositivaSeRechaza() {
        assertThatThrownBy(() -> new ExtractedField<>("F-2026/001", 0, "F-2026/001"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
