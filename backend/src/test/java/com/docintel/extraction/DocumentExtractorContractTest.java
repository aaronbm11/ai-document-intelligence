package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DocumentExtractorContractTest {

    private final FakeDocumentExtractor extractor = FakeDocumentExtractor.fromFixture(RawFixtures.INVOICE_F_2026_001);

    // Spec: extraction-schema / Requirement: Contrato del extractor de documentos / Scenario: Extracción de factura con el extractor falso
    @Test
    void extraccionDeFacturaConElExtractorFalso() {
        ExtractionResult result = extractor.extract(DocumentType.INVOICE, Map.of(1, "FACTURA Nº F-2026/001 ..."));

        assertThat(result).isInstanceOfSatisfying(InvoiceExtraction.class,
                invoice -> assertThat(invoice.number().value()).isEqualTo("F-2026/001"));
    }

    // Spec: extraction-schema / Requirement: Contrato del extractor de documentos / Scenario: Tipo no soportado rechazado
    @Test
    void tipoNoSoportadoRechazado() {
        assertThatThrownBy(() -> extractor.extract(DocumentType.UNSUPPORTED, Map.of(1, "CONTRATO")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: extraction-schema / Requirement: Contrato del extractor de documentos / Scenario: Texto por página vacío rechazado
    @Test
    void textoPorPaginaVacioRechazado() {
        assertThatThrownBy(() -> extractor.extract(DocumentType.INVOICE, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(extractor.invocationCount()).isZero();
    }

    // Spec: extraction-schema / Requirement: Contrato del extractor de documentos / Scenario: Número de página no válido rechazado
    @Test
    void numeroDePaginaNoValidoRechazado() {
        assertThatThrownBy(() -> extractor.extract(DocumentType.DELIVERY_NOTE, Map.of(0, "ALBARÁN ALB-0457")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(extractor.invocationCount()).isZero();
    }

    @Test
    void laComprobacionCompartidaRechazaTipoNuloYTextoNulo() {
        assertThatThrownBy(() -> DocumentExtractor.checkRequest(null, Map.of(1, "x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DocumentExtractor.checkRequest(DocumentType.INVOICE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Metadatos de la extracción / Scenario: El extractor falso no aporta metadatos
    @Test
    void elExtractorFalsoNoAportaMetadatos() {
        ExtractionResult result = extractor.extract(DocumentType.INVOICE, Map.of(1, "FACTURA Nº F-2026/001"));

        assertThat(result.metadata()).isEmpty();
    }
}
