package com.docintel.validation;

import static com.docintel.extraction.RawFixtures.array;
import static com.docintel.extraction.RawFixtures.object;
import static com.docintel.extraction.RawFixtures.set;
import static com.docintel.extraction.RawFixtures.setAbsent;
import static com.docintel.extraction.RawFixtures.setValue;
import static com.docintel.validation.FindingCode.CAMPO_OBLIGATORIO_AUSENTE;
import static com.docintel.validation.FindingCode.CANTIDAD_NO_POSITIVA;
import static com.docintel.validation.FindingCode.CUOTA_IVA_INCOHERENTE;
import static com.docintel.validation.FindingCode.FORMATO_INVALIDO;
import static com.docintel.validation.FindingCode.NIF_INVALIDO;
import static com.docintel.validation.FindingCode.REGLA_NO_EVALUABLE;
import static com.docintel.validation.FindingCode.SIN_LINEAS;
import static com.docintel.validation.FindingCode.SIN_RESPALDO;
import static com.docintel.validation.FindingCode.SUMA_LINEAS_INCOHERENTE;
import static com.docintel.validation.FindingCode.TOTAL_INCOHERENTE;
import static com.docintel.validation.FindingCode.VENCIMIENTO_ANTERIOR_A_EMISION;
import static com.docintel.validation.Severity.ERROR;
import static com.docintel.validation.ValidationDecision.NEEDS_REVIEW;
import static com.docintel.validation.ValidationFixtures.deliveryNote;
import static com.docintel.validation.ValidationFixtures.findingsAt;
import static com.docintel.validation.ValidationFixtures.invoice;
import static com.docintel.validation.ValidationFixtures.validateDeliveryNote;
import static com.docintel.validation.ValidationFixtures.validateInvoice;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.RawFixtures;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/** Argumentos de los hallazgos ({@code add-api-i18n}): el hallazgo lleva código y argumentos, no texto. */
class FindingArgumentsTest {

    private static Finding single(ValidationReport report, String path, FindingCode code) {
        List<Finding> findings = findingsAt(report, path).stream().filter(f -> f.code() == code).toList();
        assertThat(findings).as(code + " en " + path).hasSize(1);
        return findings.getFirst();
    }

    // Spec: field-validation / Requirement: Hallazgos de validación / Scenario: Varios errores a la vez
    @Test
    void variosErroresALaVezConSusArgumentos() {
        ObjectNode raw = setAbsent(invoice(), "number");
        setValue(raw, "issuer.taxId", "B12345678");

        ValidationReport report = validateInvoice(raw);

        assertThat(report.findings()).containsExactly(
                new Finding(CAMPO_OBLIGATORIO_AUSENTE, ERROR, "number", List.of()),
                new Finding(NIF_INVALIDO, ERROR, "issuer.taxId", List.of("B12345678")));
    }

    // Spec: field-validation / Requirement: Hallazgos de validación / Scenario: El hallazgo no tiene mensaje
    @Test
    void elHallazgoNoTieneMensaje() {
        assertThat(Arrays.stream(Finding.class.getRecordComponents()).map(RecordComponent::getName))
                .containsExactly("code", "severity", "path", "args");
    }

    // Spec: field-validation / Requirement: Incidencias de formato como hallazgos / Scenario: Texto original con caracteres especiales
    @Test
    void textoOriginalConCaracteresEspeciales() {
        ValidationReport report = validateInvoice(setValue(invoice(), "total", "12'5 {0}"));

        assertThat(findingsAt(report, "total")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(FORMATO_INVALIDO);
            assertThat(f.severity()).isEqualTo(ERROR);
            assertThat(f.args()).containsExactly("12'5 {0}");
        });
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Argumentos de los hallazgos / Scenario: Número de argumentos por código
    @Test
    void numeroDeArgumentosPorCodigo() {
        for (FindingCode code : List.of(CAMPO_OBLIGATORIO_AUSENTE, SIN_RESPALDO, SIN_LINEAS, REGLA_NO_EVALUABLE)) {
            assertThat(code.argumentCount()).as(code.name()).isZero();
        }
        for (FindingCode code : List.of(FORMATO_INVALIDO, NIF_INVALIDO, CANTIDAD_NO_POSITIVA)) {
            assertThat(code.argumentCount()).as(code.name()).isEqualTo(1);
        }
        for (FindingCode code : List.of(SUMA_LINEAS_INCOHERENTE, TOTAL_INCOHERENTE, CUOTA_IVA_INCOHERENTE,
                VENCIMIENTO_ANTERIOR_A_EMISION)) {
            assertThat(code.argumentCount()).as(code.name()).isEqualTo(2);
        }
        assertThat(FindingCode.values()).hasSize(11);
    }

    // Spec: field-validation / Requirement: Argumentos de los hallazgos / Scenario: Argumentos de cada regla
    @Test
    void argumentosDeCadaRegla() {
        // «Falta el total»
        assertThat(single(validateInvoice(setAbsent(invoice(), "total")), "total", CAMPO_OBLIGATORIO_AUSENTE)
                .args()).isEmpty();

        // «Cita que no está en la página»
        ObjectNode unsupported = set(invoice(), "total", "181,50", 1, "TOTAL 180,00 €");
        Map<Integer, String> pages = new HashMap<>(RawFixtures.pagesFromQuotes(unsupported));
        pages.put(1, pages.get(1).replace("TOTAL", "SUMA") + "\nFACTURA Nº F-2026/001\nTOTAL 181,50 €");
        assertThat(single(validateInvoice(unsupported, pages), "total", SIN_RESPALDO).args()).isEmpty();

        // «CIF con dígito de control incorrecto»
        assertThat(single(validateInvoice(setValue(invoice(), "issuer.taxId", "B12345678")), "issuer.taxId",
                NIF_INVALIDO).args()).containsExactly("B12345678");

        // «Suma incoherente»
        ObjectNode lineSum = invoice();
        setInvoiceLines(lineSum, "100,00", "50,00");
        setValue(lineSum, "taxableBase", "155,00");
        assertThat(single(validateInvoice(lineSum), "taxableBase", SUMA_LINEAS_INCOHERENTE).args())
                .containsExactly("150.00", "155.00");

        // «Albarán valorado incoherente»
        ObjectNode valued = deliveryNote();
        var lines = array(valued, "lines").removeAll();
        lines.add(object("description", "Artículo 1", "quantity", "1", "amount", "45,00"));
        lines.add(object("description", "Artículo 2", "quantity", "1", "amount", "30,00"));
        setValue(valued, "total", "80,00");
        assertThat(single(validateDeliveryNote(valued), "total", SUMA_LINEAS_INCOHERENTE).args())
                .containsExactly("75.00", "80.00");

        // «Total incoherente»
        assertThat(single(validateInvoice(setValue(invoice(), "total", "180,00")), "total", TOTAL_INCOHERENTE)
                .args()).containsExactly("180.00", "181.50");

        // «Cuota incorrecta en la segunda entrada»
        ObjectNode vat = invoice();
        var taxes = array(vat, "taxBreakdown").removeAll();
        taxes.add(object("base", "100,00", "rate", "21%", "amount", "21,00"));
        taxes.add(object("base", "50,00", "rate", "10%", "amount", "6,00"));
        assertThat(single(validateInvoice(vat), "taxBreakdown[1].amount", CUOTA_IVA_INCOHERENTE).args())
                .containsExactly("6.00", "5.0000");

        // «Vencimiento anterior»
        ObjectNode due = setValue(invoice(), "issueDate", "2026-11-27");
        setValue(due, "dueDate", "2026-11-26");
        assertThat(single(validateInvoice(due), "dueDate", VENCIMIENTO_ANTERIOR_A_EMISION).args())
                .containsExactly("2026-11-26", "2026-11-27");

        // «Albarán sin líneas»
        ObjectNode noLines = deliveryNote();
        array(noLines, "lines").removeAll();
        assertThat(single(validateDeliveryNote(noLines), "lines", SIN_LINEAS).args()).isEmpty();

        // «Cantidad negativa»
        ObjectNode negative = deliveryNote();
        array(negative, "lines").removeAll().add(object("description", "Artículo 1", "quantity", "-2"));
        assertThat(single(validateDeliveryNote(negative), "lines[0].quantity", CANTIDAD_NO_POSITIVA).args())
                .containsExactly("-2");

        // «Solo avisos sigue siendo válido»
        assertThat(single(validateInvoice(setAbsent(invoice(), "lines[1].amount")), "lines[1].amount",
                REGLA_NO_EVALUABLE).args()).isEmpty();
    }

    private static void setInvoiceLines(ObjectNode raw, String... amounts) {
        var lines = array(raw, "lines").removeAll();
        for (int i = 0; i < amounts.length; i++) {
            lines.add(object("description", "Artículo " + (i + 1), "amount", amounts[i]));
        }
    }

    // Spec: field-validation / Requirement: Argumentos de los hallazgos / Scenario: Lista de argumentos no válida
    @Test
    void listaDeArgumentosNoValida() {
        List<String> withNull = new ArrayList<>(List.of("180.00"));
        withNull.add(null);

        for (List<String> args : Arrays.<List<String>>asList(
                null, List.of("180.00"), List.of("180.00", "181.50", "0"), withNull)) {
            assertThatThrownBy(() -> new Finding(TOTAL_INCOHERENTE, ERROR, "total", args))
                    .as(String.valueOf(args))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Finding.of(TOTAL_INCOHERENTE, "total", "180.00", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Finding.of(TOTAL_INCOHERENTE, "total", (String[]) null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: field-validation / Requirement: Argumentos de los hallazgos / Scenario: Copia inmutable de los argumentos
    @Test
    void copiaInmutableDeLosArgumentos() {
        List<String> args = new ArrayList<>(List.of("180.00", "181.50"));

        Finding finding = new Finding(TOTAL_INCOHERENTE, ERROR, "total", args);
        args.set(0, "0");

        assertThat(finding.args()).containsExactly("180.00", "181.50");
        assertThatThrownBy(() -> finding.args().add("x")).isInstanceOf(UnsupportedOperationException.class);
    }
}
