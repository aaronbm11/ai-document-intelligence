package com.docintel.extraction;

import static com.docintel.extraction.DocumentType.DELIVERY_NOTE;
import static com.docintel.extraction.DocumentType.INVOICE;
import static com.docintel.extraction.DocumentType.UNSUPPORTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExtractionServiceTest {

    private final FakeDocumentExtractor extractor = FakeDocumentExtractor.fromFixture(RawFixtures.INVOICE_F_2026_001);
    private final ExtractionService service = new ExtractionService(extractor);

    // Spec: document-classification / Requirement: Solo se extraen documentos soportados y no ambiguos / Scenario: Documento no soportado no llega al extractor
    @Test
    void documentoNoSoportadoNoLlegaAlExtractor() {
        var outcome = service.process(
                new ClassificationResult(List.of(UNSUPPORTED), "Contrato de arrendamiento"),
                Map.of(1, "CONTRATO DE ARRENDAMIENTO DE LOCAL"));

        assertThat(outcome.decision()).isInstanceOf(RoutingDecision.Unsupported.class);
        assertThat(outcome.extraction()).isEmpty();
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: document-classification / Requirement: Solo se extraen documentos soportados y no ambiguos / Scenario: Documento ambiguo no llega al extractor
    @Test
    void documentoAmbiguoNoLlegaAlExtractor() {
        var outcome = service.process(
                new ClassificationResult(List.of(INVOICE, DELIVERY_NOTE), "Encabezado 'ALBARÁN-FACTURA'"),
                Map.of(1, "ALBARÁN-FACTURA 0001"));

        assertThat(outcome.decision()).isInstanceOf(RoutingDecision.NeedsReview.class);
        assertThat(outcome.extraction()).isEmpty();
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: document-classification / Requirement: Solo se extraen documentos soportados y no ambiguos / Scenario: Factura llega al extractor con su tipo
    @Test
    void facturaLlegaAlExtractorConSuTipo() {
        Map<Integer, String> pages = Map.of(1, "FACTURA Nº F-2026/001");

        var outcome = service.process(new ClassificationResult(List.of(INVOICE), "Factura"), pages);

        assertThat(extractor.invocations())
                .containsExactly(new FakeDocumentExtractor.Invocation(INVOICE, Map.of(1, "FACTURA Nº F-2026/001")));
        assertThat(outcome.decision()).isEqualTo(new RoutingDecision.Extract(INVOICE));
        assertThat(outcome.extraction()).hasValueSatisfying(result -> {
            assertThat(result).isSameAs(extractor.lastResult()).isInstanceOf(InvoiceExtraction.class);
            assertThat(((InvoiceExtraction) result).number().value()).isEqualTo("F-2026/001");
        });
    }

    // Spec: document-classification / Requirement: Solo se extraen documentos soportados y no ambiguos
    @Test
    void unExtractorQueDevuelveOtroTipoSeRechaza() {
        FakeDocumentExtractor deliveryNotes = FakeDocumentExtractor.fromFixture(RawFixtures.DELIVERY_NOTE_ALB_0457);
        DocumentExtractor wrongType = (type, pages) -> deliveryNotes.extract(DocumentType.DELIVERY_NOTE, pages);
        ExtractionService wrongService = new ExtractionService(wrongType);

        assertThatThrownBy(() -> wrongService.process(
                        new ClassificationResult(List.of(INVOICE), "Factura"), Map.of(1, "FACTURA Nº F-2026/001")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DELIVERY_NOTE")
                .hasMessageContaining("INVOICE");
    }
}
