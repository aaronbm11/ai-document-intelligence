package com.docintel.validation;

import static com.docintel.extraction.RawFixtures.set;
import static com.docintel.extraction.RawFixtures.setAbsent;
import static com.docintel.validation.FindingCode.SIN_RESPALDO;
import static com.docintel.validation.Severity.ERROR;
import static com.docintel.validation.ValidationDecision.NEEDS_REVIEW;
import static com.docintel.validation.ValidationFixtures.findingsAt;
import static com.docintel.validation.ValidationFixtures.invoice;
import static com.docintel.validation.ValidationFixtures.validateInvoice;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/** Escenarios de «Respaldo de cada campo con su cita» sobre el validador completo de facturas. */
class QuoteSupportValidationTest {

    private static void assertUnsupported(ValidationReport report, String path) {
        assertThat(findingsAt(report, path)).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(SIN_RESPALDO);
            assertThat(f.severity()).isEqualTo(ERROR);
        });
    }

    private static void assertSupported(ValidationReport report, String path) {
        assertThat(findingsAt(report, path)).noneSatisfy(f -> assertThat(f.code()).isEqualTo(SIN_RESPALDO));
    }

    /** Texto con todas las citas de la fixture salvo la del total, que se sustituye por el texto indicado. */
    private static Map<Integer, String> pagesWith(ObjectNode raw, String extraPage1Text) {
        Map<Integer, String> pages = new HashMap<>(RawFixtures.pagesFromQuotes(raw));
        pages.put(1, pages.get(1).replace("TOTAL", "SUMA") + "\n" + extraPage1Text);
        return pages;
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Cita presente con distinto espaciado y mayúsculas
    @Test
    void citaPresenteConDistintoEspaciadoYMayusculas() {
        ObjectNode raw = set(invoice(), "total", "181,50", 1, "total 181,50 €");

        ValidationReport report = validateInvoice(raw, Map.of(1, "FACTURA Nº F-2026/001\nTOTAL      181,50 €"));

        assertSupported(report, "total");
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Cita que no está en la página
    @Test
    void citaQueNoEstaEnLaPagina() {
        ObjectNode raw = set(invoice(), "total", "181,50", 1, "TOTAL 180,00 €");
        Map<Integer, String> pages = pagesWith(raw, "FACTURA Nº F-2026/001\nTOTAL 181,50 €");

        ValidationReport report = validateInvoice(raw, pages);

        assertUnsupported(report, "total");
        assertThat(report.findings()).singleElement();
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Cita en otra página
    @Test
    void citaEnOtraPagina() {
        ObjectNode raw = set(invoice(), "total", "181,50", 1, "TOTAL 181,50 €");

        ValidationReport report = validateInvoice(raw, Map.of(1, "FACTURA Nº F-2026/001", 2, "TOTAL 181,50 €"));

        assertUnsupported(report, "total");
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Valor sin cita
    @Test
    void valorSinCita() {
        ObjectNode raw = set(invoice(), "issuer.name", "Suministros Levante SL", 1, null);

        assertUnsupported(validateInvoice(raw), "issuer.name");
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Cita en blanco
    @Test
    void citaEnBlanco() {
        ObjectNode raw = set(invoice(), "issuer.name", "Suministros Levante SL", 1, "   ");

        assertUnsupported(validateInvoice(raw), "issuer.name");
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Página inexistente
    @Test
    void paginaInexistente() {
        ObjectNode raw = set(invoice(), "number", "F-2026/001", 3, "F-2026/001");
        Map<Integer, String> pages = new HashMap<>(RawFixtures.pagesFromQuotes(raw));
        pages.remove(3);
        pages.put(2, "Página 2");

        ValidationReport report = validateInvoice(raw, pages);

        assertThat(pages).containsOnlyKeys(1, 2);
        assertUnsupported(report, "number");
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Valor sin página
    @Test
    void valorSinPagina() {
        ObjectNode raw = set(invoice(), "number", "F-2026/001", null, "F-2026/001");

        assertUnsupported(validateInvoice(raw), "number");
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Campo ausente no necesita cita
    @Test
    void campoAusenteNoNecesitaCita() {
        ValidationReport report = validateInvoice(setAbsent(invoice(), "dueDate"));

        assertThat(findingsAt(report, "dueDate")).isEmpty();
    }

    // Spec: field-validation / Requirement: Respaldo de cada campo con su cita / Scenario: Campo corregido por una persona
    @Test
    void campoCorregidoPorUnaPersona() {
        ObjectNode raw = invoice();
        Map<Integer, String> pages = RawFixtures.pagesFromQuotes(raw);
        set(raw, "total", "181,50", null, null);
        set(raw, "number", "F-2026/001", null, null);
        var invoice = (InvoiceExtraction) new FakeDocumentExtractor(raw).extract(DocumentType.INVOICE, pages);

        ValidationReport corrected = new InvoiceValidator().validate(invoice, pages, Set.of("total"));
        ValidationReport uncorrected = new InvoiceValidator().validate(invoice, pages, Set.of());

        assertThat(corrected.findings()).containsExactly(Finding.of(SIN_RESPALDO, "number"));
        assertThat(uncorrected.findings())
                .containsExactly(Finding.of(SIN_RESPALDO, "number"), Finding.of(SIN_RESPALDO, "total"));
        assertThat(new InvoiceValidator().validate(invoice, pages)).isEqualTo(uncorrected);
    }
}
