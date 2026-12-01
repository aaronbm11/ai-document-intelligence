package com.docintel.validation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import com.docintel.validation.Severity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FormatIssueRuleTest {

    // Spec: field-validation / Requirement: Incidencias de formato como hallazgos
    @Test
    void unaIncidenciaEnIssueDateProduceFormatoInvalidoConElTextoOriginal() {
        var raw = RawFixtures.setValue(RawFixtures.load(RawFixtures.INVOICE_F_2026_001), "issueDate", "31/02/2026");
        var invoice = (InvoiceExtraction) new FakeDocumentExtractor(raw).extract(DocumentType.INVOICE, Map.of(1, "x"));

        List<Finding> findings = new FormatIssueRule<InvoiceExtraction>().apply(invoice, Map.of(1, "x"), Set.of());

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.code()).isEqualTo(FindingCode.FORMATO_INVALIDO);
            assertThat(finding.severity()).isEqualTo(Severity.ERROR);
            assertThat(finding.path()).isEqualTo("issueDate");
            assertThat(finding.args()).containsExactly("31/02/2026");
        });
        assertThat(RulePipeline.flaggedPaths(findings)).containsExactly("issueDate");
    }

    @Test
    void elConjuntoDeRutasSenaladasSoloIncluyeObligatoriosYFormato() {
        List<Finding> findings = List.of(
                Finding.of(FindingCode.FORMATO_INVALIDO, "total", "x"),
                Finding.of(FindingCode.CAMPO_OBLIGATORIO_AUSENTE, "number"),
                Finding.of(FindingCode.NIF_INVALIDO, "issuer.taxId", "x"));

        assertThat(RulePipeline.flaggedPaths(findings)).containsExactlyInAnyOrder("total", "number");
    }

    @Test
    void laDeduplicacionConservaElPrimeroPorCodigoYRuta() {
        // Sin mensaje, dos hallazgos solo se distinguen por sus argumentos: se usa un código que los lleva.
        Finding first = Finding.of(FindingCode.CUOTA_IVA_INCOHERENTE, "taxBreakdown[0].amount", "6.00", "5.0000");
        Finding repeated = Finding.of(FindingCode.CUOTA_IVA_INCOHERENTE, "taxBreakdown[0].amount", "7.00", "5.0000");
        Finding other = Finding.of(FindingCode.SIN_RESPALDO, "taxBreakdown[0].amount");

        assertThat(RulePipeline.deduplicate(List.of(first, repeated, other))).containsExactly(first, other);
    }
}
