package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class DocumentTypeTest {

    // Spec: document-classification / Requirement: Tipos de documento cerrados / Scenario: Conjunto de tipos
    @Test
    void elCatalogoTieneExactamenteTresTiposEnOrden() {
        assertThat(DocumentType.values())
                .containsExactly(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE, DocumentType.UNSUPPORTED);
    }

    @Test
    void convierteLosTiposConocidos() {
        assertThat(DocumentType.fromText("INVOICE")).isEqualTo(DocumentType.INVOICE);
        assertThat(DocumentType.fromText("DELIVERY_NOTE")).isEqualTo(DocumentType.DELIVERY_NOTE);
        assertThat(DocumentType.fromText("UNSUPPORTED")).isEqualTo(DocumentType.UNSUPPORTED);
    }

    // Spec: document-classification / Requirement: Tipos de documento cerrados / Scenario: Tipo desconocido rechazado
    @Test
    void unTipoDesconocidoSeRechazaYNoSeCreaClasificacion() {
        ClassificationResult[] created = new ClassificationResult[1];

        assertThatThrownBy(() -> created[0] = new ClassificationResult(
                        List.of(DocumentType.fromText("CONTRACT")), "Contrato"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CONTRACT")
                .hasMessageContaining("no es un tipo de documento válido");
        assertThat(created[0]).isNull();
    }
}
