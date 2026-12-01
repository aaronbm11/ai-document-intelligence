package com.docintel.validation;

import static com.docintel.extraction.RawFixtures.INVOICE_F_2026_001;
import static com.docintel.extraction.RawFixtures.array;
import static com.docintel.extraction.RawFixtures.object;
import static com.docintel.extraction.RawFixtures.pages;
import static com.docintel.extraction.RawFixtures.set;
import static com.docintel.extraction.RawFixtures.setAbsent;
import static com.docintel.extraction.RawFixtures.setValue;
import static com.docintel.validation.FindingCode.CAMPO_OBLIGATORIO_AUSENTE;
import static com.docintel.validation.FindingCode.CUOTA_IVA_INCOHERENTE;
import static com.docintel.validation.FindingCode.FORMATO_INVALIDO;
import static com.docintel.validation.FindingCode.NIF_INVALIDO;
import static com.docintel.validation.FindingCode.REGLA_NO_EVALUABLE;
import static com.docintel.validation.FindingCode.SIN_RESPALDO;
import static com.docintel.validation.FindingCode.SUMA_LINEAS_INCOHERENTE;
import static com.docintel.validation.FindingCode.TOTAL_INCOHERENTE;
import static com.docintel.validation.FindingCode.VENCIMIENTO_ANTERIOR_A_EMISION;
import static com.docintel.validation.Severity.ERROR;
import static com.docintel.validation.Severity.WARNING;
import static com.docintel.validation.ValidationDecision.NEEDS_REVIEW;
import static com.docintel.validation.ValidationDecision.VALID;
import static com.docintel.validation.ValidationFixtures.codes;
import static com.docintel.validation.ValidationFixtures.findingsAt;
import static com.docintel.validation.ValidationFixtures.invoice;
import static com.docintel.validation.ValidationFixtures.validateInvoice;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.InvoiceExtraction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.ObjectNode;

/** Escenarios de field-validation sobre el validador completo de facturas. */
class InvoiceValidatorTest {

    private static void setLines(ObjectNode raw, String... amounts) {
        var lines = array(raw, "lines").removeAll();
        for (int i = 0; i < amounts.length; i++) {
            lines.add(object("description", "Artículo " + (i + 1), "amount", amounts[i]));
        }
    }

    private static void setTaxes(ObjectNode raw, String[]... entries) {
        var taxes = array(raw, "taxBreakdown").removeAll();
        for (String[] entry : entries) {
            taxes.add(object("base", entry[0], "rate", entry[1], "amount", entry[2]));
        }
    }

    private static Finding finding(FindingCode code, String path) {
        return new Finding(code, code.severity(), path, java.util.Collections.nCopies(code.argumentCount(), ""));
    }

    private static void assertOnly(ValidationReport report, FindingCode code, String path) {
        assertThat(report.findings())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("args")
                .containsExactly(finding(code, path));
    }

    // --- Hallazgos de validación y decisión global ---

    // Spec: field-validation / Requirement: Hallazgos de validación / Scenario: Varios errores a la vez
    @Test
    void variosErroresALaVez() {
        ObjectNode raw = setAbsent(invoice(), "number");
        setValue(raw, "issuer.taxId", "B12345678");

        ValidationReport report = validateInvoice(raw);

        assertThat(report.findings())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("args")
                .containsExactly(finding(CAMPO_OBLIGATORIO_AUSENTE, "number"), finding(NIF_INVALIDO, "issuer.taxId"));
        assertThat(report.findings()).allSatisfy(f -> assertThat(f.severity()).isEqualTo(ERROR));
    }

    // Spec: field-validation / Requirement: Decisión global / Scenario: Factura coherente es válida
    @Test
    void facturaCoherenteEsValida() {
        ValidationReport report = validateInvoice(invoice());

        assertThat(report.decision()).isEqualTo(VALID);
        assertThat(report.findings()).isEmpty();
    }

    // Spec: field-validation / Requirement: Decisión global / Scenario: Solo avisos sigue siendo válido
    @Test
    void soloAvisosSigueSiendoValido() {
        ValidationReport report = validateInvoice(setAbsent(invoice(), "lines[1].amount"));

        assertOnly(report, REGLA_NO_EVALUABLE, "lines[1].amount");
        assertThat(report.findings().getFirst().severity()).isEqualTo(WARNING);
        assertThat(report.decision()).isEqualTo(VALID);
    }

    // Spec: field-validation / Requirement: Decisión global / Scenario: Un error obliga a revisión
    @Test
    void unErrorObligaARevision() {
        assertThat(validateInvoice(setValue(invoice(), "total", "180,00")).decision()).isEqualTo(NEEDS_REVIEW);
    }

    // --- Campos obligatorios ---

    // Spec: field-validation / Requirement: Campos obligatorios de la factura / Scenario: Falta el NIF del emisor
    @Test
    void faltaElNifDelEmisor() {
        ValidationReport report = validateInvoice(setAbsent(invoice(), "issuer.taxId"));

        assertThat(findingsAt(report, "issuer.taxId")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(CAMPO_OBLIGATORIO_AUSENTE);
            assertThat(f.severity()).isEqualTo(ERROR);
        });
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Campos obligatorios de la factura / Scenario: Falta el total
    @Test
    void faltaElTotal() {
        ValidationReport report = validateInvoice(setAbsent(invoice(), "total"));

        assertThat(findingsAt(report, "total")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(CAMPO_OBLIGATORIO_AUSENTE);
            assertThat(f.severity()).isEqualTo(ERROR);
        });
        assertThat(codes(report)).doesNotContain(REGLA_NO_EVALUABLE, TOTAL_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Campos obligatorios de la factura / Scenario: Opcionales ausentes no generan hallazgos
    @Test
    void opcionalesAusentesNoGeneranHallazgos() {
        ObjectNode raw = invoice();
        for (String path : new String[] {"series", "dueDate", "recipient.address", "currency", "paymentMethod"}) {
            setAbsent(raw, path);
        }

        ValidationReport report = validateInvoice(raw);

        assertThat(report.findings()).extracting(Finding::path)
                .doesNotContain("series", "dueDate", "recipient.address", "currency", "paymentMethod");
        assertThat(report.findings()).isEmpty();
    }

    // --- Texto en blanco en la salida bruta, con el texto de página grabado de F-2026/001 ---

    private static ValidationReport validateWithRecordedPage(ObjectNode raw) {
        return validateInvoice(raw, pages(INVOICE_F_2026_001));
    }

    @Test
    void laFacturaConSuTextoDePaginaGrabadoEsValida() {
        assertThat(validateWithRecordedPage(invoice()).decision()).isEqualTo(VALID);
    }

    // Spec: field-validation / Requirement: Campos obligatorios de la factura / Scenario: Número de factura en blanco en la salida bruta
    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void numeroDeFacturaEnBlancoEnLaSalidaBruta(String blank) {
        ValidationReport report = validateWithRecordedPage(set(invoice(), "number", blank, 1, "FACTURA Nº"));

        assertOnly(report, CAMPO_OBLIGATORIO_AUSENTE, "number");
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
        assertThat(codes(report)).doesNotContain(FORMATO_INVALIDO, SIN_RESPALDO);
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Campos obligatorios de la factura / Scenario: NIF del emisor en blanco en la salida bruta
    @Test
    void nifDelEmisorEnBlancoEnLaSalidaBruta() {
        ValidationReport report = validateWithRecordedPage(set(invoice(), "issuer.taxId", " \t", 1, "NIF"));

        assertOnly(report, CAMPO_OBLIGATORIO_AUSENTE, "issuer.taxId");
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
        assertThat(codes(report)).doesNotContain(NIF_INVALIDO, FORMATO_INVALIDO);
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Campos obligatorios de la factura / Scenario: NIF del emisor reducido al prefijo de país
    @Test
    void nifDelEmisorReducidoAlPrefijoDePais() {
        ValidationReport report = validateWithRecordedPage(set(invoice(), "issuer.taxId", "ES", 1, "NIF"));

        assertThat(findingsAt(report, "issuer.taxId")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(FORMATO_INVALIDO);
            assertThat(f.severity()).isEqualTo(ERROR);
            assertThat(f.args()).containsExactly("ES");
        });
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Campos obligatorios de la factura / Scenario: Opcionales en blanco en la salida bruta
    @Test
    void opcionalesEnBlancoEnLaSalidaBruta() {
        ObjectNode raw = set(invoice(), "series", "   ", 1, "Serie:");
        set(raw, "paymentMethod", "", 1, "Forma de pago:");

        var invoice = (InvoiceExtraction)
                new FakeDocumentExtractor(raw).extract(DocumentType.INVOICE, pages(INVOICE_F_2026_001));
        ValidationReport report = validateWithRecordedPage(raw);

        assertThat(invoice.series()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.paymentMethod()).isEqualTo(ExtractedField.absent());
        assertThat(report.findings()).isEmpty();
        assertThat(report.decision()).isEqualTo(VALID);
    }

    @Test
    void cadaObligatorioAusenteDaSuHallazgo() {
        ObjectNode raw = invoice();
        for (String path : new String[] {"number", "issueDate", "issuer.name", "issuer.taxId"}) {
            setAbsent(raw, path);
        }

        assertThat(validateInvoice(raw).findings()).extracting(Finding::path)
                .containsExactly("number", "issueDate", "issuer.name", "issuer.taxId");
    }

    // --- Suma de líneas ---

    // Spec: field-validation / Requirement: Suma de líneas igual a la base imponible / Scenario: Suma coherente
    @Test
    void sumaCoherente() {
        ObjectNode raw = invoice();
        setLines(raw, "100,00", "50,00");
        setValue(raw, "taxableBase", "150,00");

        assertThat(codes(validateInvoice(raw))).doesNotContain(SUMA_LINEAS_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Suma de líneas igual a la base imponible / Scenario: Diferencia en el límite de la tolerancia
    @Test
    void diferenciaEnElLimiteDeLaTolerancia() {
        ObjectNode raw = invoice();
        setLines(raw, "100,00", "50,00");
        setValue(raw, "taxableBase", "150,01");

        assertThat(codes(validateInvoice(raw))).doesNotContain(SUMA_LINEAS_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Suma de líneas igual a la base imponible / Scenario: Suma incoherente
    @Test
    void sumaIncoherente() {
        ObjectNode raw = invoice();
        setLines(raw, "100,00", "50,00");
        setValue(raw, "taxableBase", "155,00");

        assertThat(validateInvoice(raw).findings()).anySatisfy(f -> {
            assertThat(f.code()).isEqualTo(SUMA_LINEAS_INCOHERENTE);
            assertThat(f.severity()).isEqualTo(ERROR);
            assertThat(f.path()).isEqualTo("taxableBase");
        });
    }

    // Spec: field-validation / Requirement: Suma de líneas igual a la base imponible / Scenario: Factura sin líneas
    @Test
    void facturaSinLineasNoEvaluaLaSuma() {
        ObjectNode raw = invoice();
        setLines(raw);

        ValidationReport report = validateInvoice(raw);

        assertThat(codes(report)).doesNotContain(SUMA_LINEAS_INCOHERENTE);
        assertThat(report.findings()).noneSatisfy(f -> assertThat(f.path()).startsWith("lines"));
        assertThat(report.findings()).isEmpty();
    }

    // --- Total ---

    // Spec: field-validation / Requirement: Total coherente con base, IVA e IRPF / Scenario: IVA 21 % sin retención
    @Test
    void iva21SinRetencion() {
        assertThat(codes(validateInvoice(invoice()))).doesNotContain(TOTAL_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Total coherente con base, IVA e IRPF / Scenario: Total incoherente
    @Test
    void totalIncoherente() {
        ValidationReport report = validateInvoice(setValue(invoice(), "total", "180,00"));

        assertOnly(report, TOTAL_INCOHERENTE, "total");
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
    }

    // Spec: field-validation / Requirement: Total coherente con base, IVA e IRPF / Scenario: Diferencia de dos céntimos
    @Test
    void diferenciaDeDosCentimos() {
        assertOnly(validateInvoice(setValue(invoice(), "total", "181,52")), TOTAL_INCOHERENTE, "total");
    }

    // Spec: field-validation / Requirement: Total coherente con base, IVA e IRPF / Scenario: Con retención de IRPF
    @Test
    void conRetencionDeIrpf() {
        ObjectNode raw = invoice();
        raw.set("withholding", object("base", "150,00", "rate", "15%", "amount", "22,50"));
        setValue(raw, "total", "159,00");

        ValidationReport report = validateInvoice(raw);

        assertThat(codes(report)).doesNotContain(TOTAL_INCOHERENTE);
        assertThat(report.findings()).isEmpty();
    }

    // Spec: field-validation / Requirement: Total coherente con base, IVA e IRPF / Scenario: Varios tipos de IVA
    @Test
    void variosTiposDeIva() {
        ObjectNode raw = invoice();
        setLines(raw, "100,00", "50,00");
        setValue(raw, "taxableBase", "150,00");
        setTaxes(raw, new String[] {"100,00", "21%", "21,00"}, new String[] {"50,00", "10%", "5,00"});
        setValue(raw, "total", "176,00");

        ValidationReport report = validateInvoice(raw);

        assertThat(codes(report)).doesNotContain(TOTAL_INCOHERENTE, CUOTA_IVA_INCOHERENTE);
        assertThat(report.findings()).isEmpty();
    }

    // Spec: field-validation / Requirement: Total coherente con base, IVA e IRPF / Scenario: Base imponible ausente
    @Test
    void baseImponibleAusente() {
        ValidationReport report = validateInvoice(setAbsent(invoice(), "taxableBase"));

        assertOnly(report, CAMPO_OBLIGATORIO_AUSENTE, "taxableBase");
        assertThat(codes(report)).doesNotContain(REGLA_NO_EVALUABLE, SUMA_LINEAS_INCOHERENTE, TOTAL_INCOHERENTE);
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Total coherente con base, IVA e IRPF / Scenario: Retención parcial sin cuota
    @Test
    void retencionParcialSinCuota() {
        ObjectNode raw = invoice();
        raw.set("withholding", object("base", "150,00", "rate", "15%", "amount", null));
        setValue(raw, "total", "159,00");

        ValidationReport report = validateInvoice(raw);

        assertThat(findingsAt(report, "withholding.amount")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(REGLA_NO_EVALUABLE);
            assertThat(f.severity()).isEqualTo(WARNING);
        });
        assertThat(codes(report)).doesNotContain(TOTAL_INCOHERENTE);
    }

    // --- Cuota de IVA ---

    // Spec: field-validation / Requirement: Cuota de IVA coherente con base y tipo / Scenario: Cuota correcta
    @Test
    void cuotaCorrecta() {
        assertThat(codes(validateInvoice(invoice()))).doesNotContain(CUOTA_IVA_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Cuota de IVA coherente con base y tipo / Scenario: Cuota incorrecta en la segunda entrada
    @Test
    void cuotaIncorrectaEnLaSegundaEntrada() {
        ObjectNode raw = invoice();
        setTaxes(raw, new String[] {"100,00", "21%", "21,00"}, new String[] {"50,00", "10%", "6,00"});

        ValidationReport report = validateInvoice(raw);

        assertThat(report.findings()).filteredOn(f -> f.code() == CUOTA_IVA_INCOHERENTE)
                .singleElement()
                .satisfies(f -> {
                    assertThat(f.path()).isEqualTo("taxBreakdown[1].amount");
                    assertThat(f.severity()).isEqualTo(ERROR);
                });
    }

    @Test
    void laCuotaSeComparaSinRedondearAntes() {
        ObjectNode raw = invoice();
        // 33,33 × 21 / 100 = 6,9993 → la cuota 7,00 está dentro de ±0,01 sin redondear la esperada.
        setTaxes(raw, new String[] {"33,33", "21%", "7,00"});

        assertThat(codes(validateInvoice(raw))).doesNotContain(CUOTA_IVA_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Cuota de IVA coherente con base y tipo / Scenario: Tipo ausente en una entrada
    @Test
    void tipoAusenteEnUnaEntrada() {
        ObjectNode raw = invoice();
        setTaxes(raw, new String[] {"150,00", null, "31,50"});

        ValidationReport report = validateInvoice(raw);

        assertOnly(report, REGLA_NO_EVALUABLE, "taxBreakdown[0].rate");
        assertThat(report.findings().getFirst().severity()).isEqualTo(WARNING);
    }

    // --- Regla de coherencia no evaluable ---

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Orden de entradas de cada regla
    @Test
    void ordenDeEntradasDeLaSumaDeLineas() {
        ObjectNode raw = invoice();
        setLines(raw, null, null);
        // La primera entrada ausente de la suma de líneas es lines[0].amount, antes que lines[1].amount.
        assertThat(findingsAt(validateInvoice(raw), "lines[0].amount")).extracting(Finding::code)
                .containsExactly(REGLA_NO_EVALUABLE);
        assertThat(findingsAt(validateInvoice(raw), "lines[1].amount")).isEmpty();
    }

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Orden de entradas de cada regla
    @Test
    void ordenDeEntradasDeLaCuotaDeIva() {
        ObjectNode raw = invoice();
        setTaxes(raw, new String[] {null, null, "31,50"});

        ValidationReport report = validateInvoice(raw);

        // Cuota: base antes que rate. El total no depende de base ni rate.
        assertOnly(report, REGLA_NO_EVALUABLE, "taxBreakdown[0].base");
    }

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Orden de entradas de cada regla
    @Test
    void ordenDeEntradasDelTotalEmpiezaPorLaBase() {
        ObjectNode raw = setValue(invoice(), "taxableBase", "1.25,50"); // FORMATO_INVALIDO: ya señalada
        setLines(raw); // sin líneas para aislar la regla del total
        setTaxes(raw, new String[] {"150,00", "21%", null});

        ValidationReport report = validateInvoice(raw);

        // taxableBase está señalada, así que el aviso del total salta a taxBreakdown[0].amount.
        assertThat(report.findings())
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("args")
                .containsExactly(finding(FORMATO_INVALIDO, "taxableBase"),
                        finding(REGLA_NO_EVALUABLE, "taxBreakdown[0].amount"));
    }

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Importe de línea con formato inválido
    @Test
    void importeDeLineaConFormatoInvalido() {
        ValidationReport report = validateInvoice(
                com.docintel.extraction.RawFixtures.set(invoice(), "lines[1].amount", "12,5,0", 1, "12,5,0"));

        assertThat(findingsAt(report, "lines[1].amount")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(FORMATO_INVALIDO);
            assertThat(f.severity()).isEqualTo(ERROR);
        });
        assertThat(codes(report)).doesNotContain(REGLA_NO_EVALUABLE);
    }

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Dos importes de línea ausentes
    @Test
    void dosImportesDeLineaAusentes() {
        ObjectNode raw = invoice();
        setLines(raw, "100,00", null, null);
        setValue(raw, "taxableBase", "150,00");

        ValidationReport report = validateInvoice(raw);

        assertThat(report.findings()).filteredOn(f -> f.code() == REGLA_NO_EVALUABLE)
                .singleElement()
                .satisfies(f -> assertThat(f.path()).isEqualTo("lines[1].amount"));
        assertThat(codes(report)).doesNotContain(SUMA_LINEAS_INCOHERENTE);
    }

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Cuota de IVA ausente
    @Test
    void cuotaDeIvaAusente() {
        ObjectNode raw = invoice();
        setTaxes(raw, new String[] {"150,00", "21%", null});

        ValidationReport report = validateInvoice(raw);

        assertOnly(report, REGLA_NO_EVALUABLE, "taxBreakdown[0].amount");
        assertThat(report.findings().getFirst().severity()).isEqualTo(WARNING);
        assertThat(codes(report)).doesNotContain(CUOTA_IVA_INCOHERENTE, TOTAL_INCOHERENTE);
        assertThat(report.decision()).isEqualTo(VALID);
    }

    // Spec: field-validation / Requirement: Regla de coherencia no evaluable / Scenario: Orden de entradas en la regla del total
    @Test
    void ordenDeEntradasEnLaReglaDelTotal() {
        ObjectNode raw = invoice();
        setTaxes(raw, new String[] {"150,00", "21%", null});
        raw.set("withholding", object("base", "150,00", "rate", "15%", "amount", null));
        setValue(raw, "total", "159,00");

        ValidationReport report = validateInvoice(raw);

        assertOnly(report, REGLA_NO_EVALUABLE, "taxBreakdown[0].amount");
        assertThat(findingsAt(report, "withholding.amount")).isEmpty();
        assertThat(codes(report)).doesNotContain(CUOTA_IVA_INCOHERENTE, TOTAL_INCOHERENTE);
        assertThat(report.decision()).isEqualTo(VALID);
    }

    // --- Vencimiento ---

    // Spec: field-validation / Requirement: Vencimiento posterior o igual a la emisión / Scenario: Vencimiento el mismo día
    @Test
    void vencimientoElMismoDia() {
        ObjectNode raw = setValue(invoice(), "issueDate", "2026-11-27");
        setValue(raw, "dueDate", "2026-11-27");

        assertThat(codes(validateInvoice(raw))).doesNotContain(VENCIMIENTO_ANTERIOR_A_EMISION);
    }

    // Spec: field-validation / Requirement: Vencimiento posterior o igual a la emisión / Scenario: Vencimiento anterior
    @Test
    void vencimientoAnterior() {
        ObjectNode raw = setValue(invoice(), "issueDate", "2026-11-27");
        setValue(raw, "dueDate", "2026-11-26");

        ValidationReport report = validateInvoice(raw);

        assertOnly(report, VENCIMIENTO_ANTERIOR_A_EMISION, "dueDate");
        assertThat(report.findings().getFirst().severity()).isEqualTo(ERROR);
    }

    // --- Incidencias de formato ---

    // Spec: field-validation / Requirement: Incidencias de formato como hallazgos / Scenario: Fecha de emisión inexistente
    @Test
    void fechaDeEmisionInexistente() {
        ValidationReport report = validateInvoice(setValue(invoice(), "issueDate", "31/02/2026"));

        assertThat(findingsAt(report, "issueDate")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(FORMATO_INVALIDO);
            assertThat(f.severity()).isEqualTo(ERROR);
            assertThat(f.args()).containsExactly("31/02/2026");
        });
        assertThat(codes(report)).doesNotContain(CAMPO_OBLIGATORIO_AUSENTE);
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }

    // Spec: field-validation / Requirement: Incidencias de formato como hallazgos
    @Test
    void unElementoDeLineaQueNoEsObjetoObligaARevision() {
        ObjectNode raw = invoice();
        setLines(raw, "100,00", "50,00");
        array(raw, "lines").add("basura");

        ValidationReport report = validateInvoice(raw);

        assertThat(findingsAt(report, "lines[2]")).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(FORMATO_INVALIDO);
            assertThat(f.args()).containsExactly("\"basura\"");
        });
        assertThat(report.decision()).isEqualTo(NEEDS_REVIEW);
    }
}
