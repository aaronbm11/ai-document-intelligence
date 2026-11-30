package com.docintel;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionOutcome;
import com.docintel.extraction.ExtractionService;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import com.docintel.extraction.RoutingDecision;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import com.docintel.validation.InvoiceValidator;
import com.docintel.validation.ValidationDecision;
import com.docintel.validation.ValidationReport;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/**
 * Extremo a extremo sin LLM: fixture bruta → extractor falso → normalización → validación con el texto por página.
 * Se ejecuta en {@code ./mvnw -o verify} sin {@code ANTHROPIC_API_KEY}.
 */
class EndToEndWithoutLlmTest {

    private static final Map<Integer, String> PAGES = RawFixtures.pages(RawFixtures.INVOICE_F_2026_001);

    private static ValidationReport process(ObjectNode raw, FakeDocumentExtractor[] extractorOut) {
        FakeDocumentExtractor extractor = new FakeDocumentExtractor(raw);
        extractorOut[0] = extractor;
        ExtractionOutcome outcome = new ExtractionService(extractor).process(
                new ClassificationResult(List.of(DocumentType.INVOICE), "Contiene 'FACTURA Nº F-2026/001'"), PAGES);
        assertThat(outcome.decision()).isEqualTo(new RoutingDecision.Extract(DocumentType.INVOICE));
        InvoiceExtraction invoice = (InvoiceExtraction) outcome.extraction().orElseThrow();
        return new InvoiceValidator().validate(invoice, PAGES);
    }

    // Spec: extraction-schema / Requirement: Independencia del proveedor de LLM / Scenario: Los tests no llaman a un LLM real
    @Test
    void facturaDe18150EsValida() {
        FakeDocumentExtractor[] extractor = new FakeDocumentExtractor[1];

        ValidationReport report = process(RawFixtures.load(RawFixtures.INVOICE_F_2026_001), extractor);

        assertThat(report.decision()).isEqualTo(ValidationDecision.VALID);
        assertThat(report.findings()).isEmpty();
        assertThat(extractor[0].invocationCount()).isEqualTo(1);
        assertThat(extractor[0].lastResult().metadata()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Independencia del proveedor de LLM / Scenario: Los tests no llaman a un LLM real
    @Test
    void mismaFacturaConTotal18000NecesitaRevision() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, "total", "180,00", 1, "TOTAL 181,50");

        ValidationReport report = process(raw, new FakeDocumentExtractor[1]);

        assertThat(report.decision()).isEqualTo(ValidationDecision.NEEDS_REVIEW);
        assertThat(report.findings()).extracting(Finding::code).containsExactly(FindingCode.TOTAL_INCOHERENTE);
    }
}
