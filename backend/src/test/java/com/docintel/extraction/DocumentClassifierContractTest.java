package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

/** Contrato del puerto {@link DocumentClassifier}, probado con el clasificador falso. */
class DocumentClassifierContractTest {

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos / Scenario: Clasificación con el clasificador falso
    @Test
    void clasificacionConElClasificadorFalso() {
        FakeDocumentClassifier classifier =
                FakeDocumentClassifier.returning(List.of(DocumentType.INVOICE), "Contiene 'FACTURA Nº F-2026/001'");

        ClassifierOutput output = classifier.classify(Map.of(1, "FACTURA Nº F-2026/001"));

        assertThat(output.classification().resolvedType()).contains(DocumentType.INVOICE);
        assertThat(output.metadata()).isEmpty();
        assertThat(classifier.invocationCount()).isEqualTo(1);
        assertThat(classifier.onlyInvocation()).isEqualTo(Map.of(1, "FACTURA Nº F-2026/001"));
    }

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos / Scenario: Metadatos de la clasificación
    @Test
    void metadatosDeLaClasificacion() {
        ExtractionMetadata metadata = new ExtractionMetadata("anthropic", "claude-haiku-5-5", "classification/v1",
                1000, 50, 800, new BigDecimal("0.000125"));
        FakeDocumentClassifier classifier = FakeDocumentClassifier
                .returning(List.of(DocumentType.DELIVERY_NOTE), "Albarán").withMetadata(metadata);

        ClassifierOutput output = classifier.classify(Map.of(1, "ALBARÁN ALB-0457"));

        assertThat(output.metadata()).containsSame(metadata);
        assertThat(output.metadata().orElseThrow()).isEqualTo(new ExtractionMetadata("anthropic", "claude-haiku-5-5",
                "classification/v1", 1000, 50, 800, new BigDecimal("0.000125")));
    }

    static Stream<Map<Integer, String>> invalidRequests() {
        Map<Integer, String> nullText = new HashMap<>();
        nullText.put(1, null);
        return Stream.of(Map.of(), null, Map.of(0, "FACTURA"), nullText);
    }

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos / Scenario: Texto por página vacío rechazado
    @ParameterizedTest
    @MethodSource("invalidRequests")
    void textoPorPaginaVacioRechazado(Map<Integer, String> pageTexts) {
        assertThatThrownBy(() -> DocumentClassifier.checkRequest(pageTexts))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos / Scenario: Texto por página vacío rechazado
    @ParameterizedTest
    @MethodSource("invalidRequests")
    void elClasificadorFalsoAplicaLaComprobacionSinRegistrar(Map<Integer, String> pageTexts) {
        FakeDocumentClassifier classifier = FakeDocumentClassifier.returning(DocumentType.INVOICE);

        assertThatThrownBy(() -> classifier.classify(pageTexts)).isInstanceOf(IllegalArgumentException.class);
        assertThat(classifier.invocationCount()).isZero();
    }

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos / Scenario: Salida sin clasificación rechazada
    @Test
    void salidaSinClasificacionRechazada() {
        assertThatThrownBy(() -> new ClassifierOutput(null, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClassifierOutput(
                        new ClassificationResult(List.of(DocumentType.INVOICE), "Factura"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos / Scenario: Fallo del clasificador
    @Test
    void falloDelClasificador() {
        ExtractionFailedException failure =
                new ExtractionFailedException(ExtractionFailureReason.RATE_LIMITED, "límite de peticiones", null);
        FakeDocumentClassifier classifier = FakeDocumentClassifier.failingWith(failure);

        assertThatThrownBy(() -> classifier.classify(Map.of(1, "FACTURA Nº F-2026/001")))
                .isSameAs(failure)
                .satisfies(thrown -> {
                    ExtractionFailedException e = (ExtractionFailedException) thrown;
                    assertThat(e.reason()).isEqualTo(ExtractionFailureReason.RATE_LIMITED);
                    assertThat(e.reason().retryable()).isTrue();
                });
        assertThat(classifier.invocationCount()).isEqualTo(1);
    }

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos
    @Test
    void excepcionInesperadaDelClasificadorFalso() {
        IllegalStateException failure = new IllegalStateException("fallo interno");
        FakeDocumentClassifier classifier = FakeDocumentClassifier.throwing(failure);

        assertThatThrownBy(() -> classifier.classify(Map.of(1, "x"))).isSameAs(failure);
        assertThat(classifier.invocationCount()).isEqualTo(1);
    }

    // Spec: document-classification / Requirement: Contrato del clasificador de documentos
    @Test
    void elExtractorFalsoAdjuntaLosMetadatosDados() {
        ExtractionMetadata metadata = new ExtractionMetadata("anthropic", "claude-opus-5-5", "invoice/v1",
                1200, 350, 2300, new BigDecimal("0.0118"));
        FakeDocumentExtractor extractor =
                FakeDocumentExtractor.fromFixture(RawFixtures.INVOICE_F_2026_001).withMetadata(metadata);

        ExtractionResult result = extractor.extract(DocumentType.INVOICE,
                RawFixtures.pages(RawFixtures.INVOICE_F_2026_001));

        assertThat(result.metadata()).contains(metadata);
        assertThat(extractor.invocationCount()).isEqualTo(1);
    }
}
