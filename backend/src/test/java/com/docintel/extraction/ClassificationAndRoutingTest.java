package com.docintel.extraction;

import static com.docintel.extraction.DocumentType.DELIVERY_NOTE;
import static com.docintel.extraction.DocumentType.INVOICE;
import static com.docintel.extraction.DocumentType.UNSUPPORTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ClassificationAndRoutingTest {

    // Spec: document-classification / Requirement: Representación del resultado de clasificación / Scenario: Un único candidato
    @Test
    void unUnicoCandidatoEsElTipoResuelto() {
        var result = new ClassificationResult(List.of(INVOICE), "Contiene 'FACTURA Nº F-2026/001'");

        assertThat(result.resolvedType()).contains(INVOICE);
        assertThat(result.isAmbiguous()).isFalse();
    }

    // Spec: document-classification / Requirement: Representación del resultado de clasificación / Scenario: Varios candidatos
    @Test
    void variosCandidatosSonAmbiguosYSinTipoResuelto() {
        var result = new ClassificationResult(List.of(INVOICE, DELIVERY_NOTE), "Encabezado 'ALBARÁN-FACTURA'");

        assertThat(result.isAmbiguous()).isTrue();
        assertThat(result.resolvedType()).isEmpty();
    }

    // Spec: document-classification / Requirement: Representación del resultado de clasificación / Scenario: Lista de candidatos vacía
    @Test
    void listaDeCandidatosVaciaSeRechaza() {
        assertThatThrownBy(() -> new ClassificationResult(List.of(), "motivo"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-classification / Requirement: Representación del resultado de clasificación / Scenario: Motivo nulo o en blanco
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "   ")
    void motivoNuloOEnBlancoSeRechaza(String reason) {
        assertThatThrownBy(() -> new ClassificationResult(List.of(INVOICE), reason))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-classification / Requirement: Representación del resultado de clasificación / Scenario: Candidatos duplicados
    @Test
    void candidatosDuplicadosSeRechazan() {
        assertThatThrownBy(() -> new ClassificationResult(List.of(INVOICE, INVOICE), "motivo"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-classification / Requirement: Decisión de enrutado según la clasificación / Scenario: Factura va a extracción
    @Test
    void facturaVaAExtraccion() {
        var decision = RoutingDecision.of(new ClassificationResult(List.of(INVOICE), "Factura"));

        assertThat(decision).isEqualTo(new RoutingDecision.Extract(INVOICE));
    }

    // Spec: document-classification / Requirement: Decisión de enrutado según la clasificación / Scenario: Albarán va a extracción
    @Test
    void albaranVaAExtraccion() {
        var decision = RoutingDecision.of(new ClassificationResult(List.of(DELIVERY_NOTE), "Albarán"));

        assertThat(decision).isEqualTo(new RoutingDecision.Extract(DELIVERY_NOTE));
    }

    // Spec: document-classification / Requirement: Decisión de enrutado según la clasificación / Scenario: Contrato marcado como no soportado
    @Test
    void contratoMarcadoComoNoSoportado() {
        String reason = "Contrato de arrendamiento, no es factura ni albarán";

        var decision = RoutingDecision.of(new ClassificationResult(List.of(UNSUPPORTED), reason));

        assertThat(decision).isEqualTo(new RoutingDecision.Unsupported(reason));
    }

    // Spec: document-classification / Requirement: Decisión de enrutado según la clasificación / Scenario: Ambigüedad entre factura y no soportado
    @Test
    void ambiguedadEntreFacturaYNoSoportadoVaARevision() {
        var decision = RoutingDecision.of(
                new ClassificationResult(List.of(INVOICE, UNSUPPORTED), "Parece una factura proforma"));

        assertThat(decision).isInstanceOfSatisfying(RoutingDecision.NeedsReview.class, review -> {
            assertThat(review.candidates()).containsExactly(INVOICE, UNSUPPORTED);
            assertThat(review.reason()).isEqualTo("Parece una factura proforma");
        });
    }
}
