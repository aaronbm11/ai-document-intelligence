package com.docintel.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Validación y copia del contenido de {@link NewDocument}. */
class NewDocumentTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant CREATED_AT = Instant.parse("2026-12-02T10:00:00.123456Z");

    private final byte[] pdf = PipelineFixtures.invoicePdf();
    private final PipelineResult.Completed result = PersistenceFixtures.completeInvoice(pdf);
    private final String sha256 = DocumentService.sha256(pdf);

    // Spec: document-persistence / Requirement: Documento nuevo válido / Scenario: Valores no válidos
    @Test
    void valoresNoValidos() {
        assertThat(new NewDocument(ID, sha256, CREATED_AT, pdf, result).id()).isEqualTo(ID);

        assertThatThrownBy(() -> new NewDocument(ID, sha256.toUpperCase(), CREATED_AT, pdf, result))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewDocument(ID, sha256.substring(1), CREATED_AT, pdf, result))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewDocument(ID, sha256, CREATED_AT, new byte[0], result))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewDocument(ID, sha256, CREATED_AT, Arrays.copyOf(pdf, pdf.length - 1), result))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewDocument(null, sha256, CREATED_AT, pdf, result))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-persistence / Requirement: Documento nuevo válido
    @Test
    void contenidoFechaYResultadoNulos() {
        assertThatThrownBy(() -> new NewDocument(ID, sha256, CREATED_AT, null, result))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewDocument(ID, sha256, null, pdf, result))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewDocument(ID, sha256, CREATED_AT, pdf, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewDocument(ID, null, CREATED_AT, pdf, result))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-persistence / Requirement: Documento nuevo válido / Scenario: Copia del contenido
    @Test
    void copiaDelContenido() {
        byte[] array = pdf.clone();
        NewDocument document = new NewDocument(ID, sha256, CREATED_AT, array, result);

        array[0] = 'X';

        assertThat(new String(document.content(), 0, 5, StandardCharsets.US_ASCII))
                .isEqualTo("%PDF-");
    }
}
