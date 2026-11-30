package com.docintel.validation;

import static com.docintel.extraction.RawFixtures.array;
import static com.docintel.extraction.RawFixtures.object;
import static com.docintel.extraction.RawFixtures.setAbsent;
import static com.docintel.extraction.RawFixtures.setValue;
import static com.docintel.validation.FindingCode.CAMPO_OBLIGATORIO_AUSENTE;
import static com.docintel.validation.FindingCode.CANTIDAD_NO_POSITIVA;
import static com.docintel.validation.FindingCode.REGLA_NO_EVALUABLE;
import static com.docintel.validation.FindingCode.SIN_LINEAS;
import static com.docintel.validation.FindingCode.SUMA_LINEAS_INCOHERENTE;
import static com.docintel.validation.Severity.ERROR;
import static com.docintel.validation.Severity.WARNING;
import static com.docintel.validation.ValidationDecision.NEEDS_REVIEW;
import static com.docintel.validation.ValidationDecision.VALID;
import static com.docintel.validation.ValidationFixtures.codes;
import static com.docintel.validation.ValidationFixtures.deliveryNote;
import static com.docintel.validation.ValidationFixtures.findingsAt;
import static com.docintel.validation.ValidationFixtures.validateDeliveryNote;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/** Escenarios de field-validation sobre el validador completo de albaranes. */
class DeliveryNoteValidatorTest {

    private static void setQuantities(ObjectNode raw, String... quantities) {
        var lines = array(raw, "lines").removeAll();
        for (int i = 0; i < quantities.length; i++) {
            lines.add(object("description", "Artículo " + (i + 1), "quantity", quantities[i]));
        }
    }

    private static void setAmounts(ObjectNode raw, String... amounts) {
        var lines = array(raw, "lines").removeAll();
        for (int i = 0; i < amounts.length; i++) {
            lines.add(object("description", "Artículo " + (i + 1), "quantity", "1", "amount", amounts[i]));
        }
    }

    private static void assertSingle(ValidationReport report, String path, FindingCode code) {
        assertThat(findingsAt(report, path)).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(code);
            assertThat(f.severity()).isEqualTo(code.severity());
        });
    }

    @Test
    void albaranDeLaFixtureEsValido() {
        ValidationReport report = validateDeliveryNote(deliveryNote());

        assertThat(report.findings()).isEmpty();
        assertThat(report.decision()).isEqualTo(VALID);
    }

    // Spec: field-validation / Requirement: Campos obligatorios del albarán / Scenario: Falta la fecha del albarán
    @Test
    void faltaLaFechaDelAlbaran() {
        ObjectNode raw = setValue(deliveryNote(), "number", "ALB-0457");
        setValue(raw, "supplier.name", "Suministros Levante SL");
        setAbsent(raw, "date");

        ValidationReport report = validateDeliveryNote(raw);

        assertSingle(report, "date", CAMPO_OBLIGATORIO_AUSENTE);
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    @Test
    void faltanNumeroYProveedor() {
        ObjectNode raw = setAbsent(deliveryNote(), "number");
        setAbsent(raw, "supplier.name");

        assertThat(validateDeliveryNote(raw).findings()).extracting(Finding::path)
                .containsExactly("number", "supplier.name");
    }

    // Spec: field-validation / Requirement: Albarán con al menos una línea / Scenario: Albarán sin líneas
    @Test
    void albaranSinLineas() {
        ObjectNode raw = deliveryNote();
        setQuantities(raw);

        ValidationReport report = validateDeliveryNote(raw);

        assertSingle(report, "lines", SIN_LINEAS);
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
    }

    // Spec: field-validation / Requirement: Cantidades de albarán positivas / Scenario: Cantidad cero
    @Test
    void cantidadCero() {
        ObjectNode raw = deliveryNote();
        setQuantities(raw, "10", "0");

        ValidationReport report = validateDeliveryNote(raw);

        assertSingle(report, "lines[1].quantity", CANTIDAD_NO_POSITIVA);
        assertThat(findingsAt(report, "lines[0].quantity")).isEmpty();
    }

    // Spec: field-validation / Requirement: Cantidades de albarán positivas / Scenario: Cantidad negativa
    @Test
    void cantidadNegativa() {
        ObjectNode raw = deliveryNote();
        setQuantities(raw, "-2");

        assertSingle(validateDeliveryNote(raw), "lines[0].quantity", CANTIDAD_NO_POSITIVA);
    }

    // Spec: field-validation / Requirement: Cantidades de albarán positivas / Scenario: Cantidad ausente
    @Test
    void cantidadAusente() {
        ObjectNode raw = deliveryNote();
        array(raw, "lines").removeAll().add(object("description", "Cemento 25 kg", "quantity", null));

        ValidationReport report = validateDeliveryNote(raw);

        assertSingle(report, "lines[0].quantity", CAMPO_OBLIGATORIO_AUSENTE);
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
    }

    // Spec: field-validation / Requirement: Cantidades de albarán positivas / Scenario: Cantidad decimal positiva
    @Test
    void cantidadDecimalPositiva() {
        ObjectNode raw = deliveryNote();
        setQuantities(raw, "0,5");

        assertThat(findingsAt(validateDeliveryNote(raw), "lines[0].quantity")).isEmpty();
    }

    @Test
    void cantidadConFormatoInvalidoNoDuplicaElObligatorio() {
        ObjectNode raw = deliveryNote();
        setQuantities(raw, "cien");

        assertSingle(validateDeliveryNote(raw), "lines[0].quantity", FindingCode.FORMATO_INVALIDO);
    }

    // Spec: field-validation / Requirement: Albarán valorado coherente con su total / Scenario: Albarán valorado coherente
    @Test
    void albaranValoradoCoherente() {
        ObjectNode raw = deliveryNote();
        setAmounts(raw, "45,00", "30,00");
        setValue(raw, "total", "75,00");

        ValidationReport report = validateDeliveryNote(raw);

        assertThat(codes(report)).doesNotContain(SUMA_LINEAS_INCOHERENTE);
        assertThat(report.findings()).isEmpty();
    }

    // Spec: field-validation / Requirement: Albarán valorado coherente con su total / Scenario: Albarán valorado incoherente
    @Test
    void albaranValoradoIncoherente() {
        ObjectNode raw = deliveryNote();
        setAmounts(raw, "45,00", "30,00");
        setValue(raw, "total", "80,00");

        ValidationReport report = validateDeliveryNote(raw);

        assertSingle(report, "total", SUMA_LINEAS_INCOHERENTE);
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
    }

    // Spec: field-validation / Requirement: Albarán valorado coherente con su total / Scenario: Albarán no valorado con total
    @Test
    void albaranNoValoradoConTotal() {
        ObjectNode raw = setValue(deliveryNote(), "total", "75,00");

        assertThat(codes(validateDeliveryNote(raw))).doesNotContain(SUMA_LINEAS_INCOHERENTE, REGLA_NO_EVALUABLE);
    }

    // Spec: field-validation / Requirement: Albarán valorado coherente con su total / Scenario: Albarán valorado sin total
    @Test
    void albaranValoradoSinTotal() {
        ObjectNode raw = deliveryNote();
        setAmounts(raw, "45,00", "30,00");
        setAbsent(raw, "total");

        assertThat(codes(validateDeliveryNote(raw))).doesNotContain(SUMA_LINEAS_INCOHERENTE, REGLA_NO_EVALUABLE);
    }

    // Spec: field-validation / Requirement: Albarán valorado coherente con su total / Scenario: Albarán valorado con un importe de línea ausente
    @Test
    void albaranValoradoConUnImporteDeLineaAusente() {
        ObjectNode raw = deliveryNote();
        setAmounts(raw, "45,00", null);
        setValue(raw, "total", "75,00");

        ValidationReport report = validateDeliveryNote(raw);

        assertSingle(report, "lines[1].amount", REGLA_NO_EVALUABLE);
        assertThat(report.findings().getFirst().severity()).isEqualTo(WARNING);
        assertThat(codes(report)).doesNotContain(SUMA_LINEAS_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Orden de entradas de cada regla
    @Test
    void ordenDeEntradasDelAlbaranValorado() {
        ObjectNode raw = deliveryNote();
        setAmounts(raw, "45,00", null, null);
        setValue(raw, "total", "75,00");

        ValidationReport report = validateDeliveryNote(raw);

        assertThat(report.findings()).extracting(Finding::path).containsExactly("lines[1].amount");
    }
}
