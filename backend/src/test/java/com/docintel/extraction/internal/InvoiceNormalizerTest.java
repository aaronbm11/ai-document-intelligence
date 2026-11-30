package com.docintel.extraction.internal;

import static com.docintel.extraction.RawFixtures.INVOICE_F_2026_001;
import static com.docintel.extraction.RawFixtures.array;
import static com.docintel.extraction.RawFixtures.load;
import static com.docintel.extraction.RawFixtures.object;
import static com.docintel.extraction.RawFixtures.set;
import static com.docintel.extraction.RawFixtures.setAbsent;
import static com.docintel.extraction.RawFixtures.setValue;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.FormatIssue;
import com.docintel.extraction.InvoiceExtraction;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class InvoiceNormalizerTest {

    private final RawExtractionNormalizer normalizer = new RawExtractionNormalizer();

    private static ObjectNode raw() {
        return load(INVOICE_F_2026_001);
    }

    private InvoiceExtraction normalize(ObjectNode raw) {
        return normalizer.normalizeInvoice(raw);
    }

    @Test
    void laFixtureCompletaSeNormalizaSinIncidencias() {
        InvoiceExtraction invoice = normalize(raw());

        assertThat(invoice.formatIssues()).isEmpty();
        assertThat(invoice.metadata()).isEmpty();
        assertThat(invoice.number()).isEqualTo(new ExtractedField<>("F-2026/001", 1, "FACTURA Nº F-2026/001"));
        assertThat(invoice.total().value()).isEqualTo(new BigDecimal("181.50"));
    }

    // Spec: extraction-schema / Requirement: Cualquier campo puede llegar ausente / Scenario: Factura sin número se normaliza
    @Test
    void facturaSinNumeroSeNormaliza() {
        ObjectNode raw = setAbsent(raw(), "number");
        setValue(raw, "total", "181,50");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.number()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.total().value()).isEqualTo(new BigDecimal("181.50"));
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Los campos ausentes no se infieren / Scenario: Moneda no deducida del símbolo del importe
    @Test
    void monedaNoDeducidaDelSimboloDelImporte() {
        ObjectNode raw = set(raw(), "total", "181,50 €", 1, "TOTAL 181,50 €");
        setAbsent(raw, "currency");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.total().value()).isEqualTo(new BigDecimal("181.50"));
        assertThat(invoice.currency().value()).isNull();
    }

    // Spec: extraction-schema / Requirement: Los campos ausentes no se infieren / Scenario: Vencimiento no calculado
    @Test
    void vencimientoNoCalculado() {
        ObjectNode raw = setValue(raw(), "issueDate", "27/11/2026");
        setValue(raw, "paymentMethod", "Transferencia a 30 días");
        setAbsent(raw, "dueDate");

        assertThat(normalize(raw).dueDate().value()).isNull();
    }

    // Spec: extraction-schema / Requirement: Los campos ausentes no se infieren / Scenario: Base imponible no calculada a partir de las líneas
    @Test
    void baseImponibleNoCalculadaAPartirDeLasLineas() {
        ObjectNode raw = setValue(raw(), "lines[0].amount", "100,00");
        setValue(raw, "lines[1].amount", "50,00");
        setAbsent(raw, "taxableBase");

        assertThat(normalize(raw).taxableBase().value()).isNull();
    }

    // Spec: extraction-schema / Requirement: Campos de cabecera de la factura / Scenario: Cabecera completa
    @Test
    void cabeceraCompleta() {
        ObjectNode raw = setValue(raw(), "number", "001");
        setValue(raw, "series", "F-2026");
        setValue(raw, "issueDate", "27/11/2026");
        setValue(raw, "dueDate", "27/12/2026");
        setValue(raw, "taxableBase", "150,00");
        setValue(raw, "total", "181,50");
        setValue(raw, "currency", "EUR");
        setValue(raw, "paymentMethod", "Transferencia");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.number().value()).isEqualTo("001");
        assertThat(invoice.series().value()).isEqualTo("F-2026");
        assertThat(invoice.issueDate().value()).isEqualTo(LocalDate.of(2026, 11, 27));
        assertThat(invoice.dueDate().value()).isEqualTo(LocalDate.of(2026, 12, 27));
        assertThat(invoice.taxableBase().value()).isEqualTo(new BigDecimal("150.00"));
        assertThat(invoice.total().value()).isEqualTo(new BigDecimal("181.50"));
        assertThat(invoice.currency().value()).isEqualTo("EUR");
        assertThat(invoice.paymentMethod().value()).isEqualTo("Transferencia");
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Campos de cabecera de la factura / Scenario: Cabecera mínima
    @Test
    void cabeceraMinima() {
        ObjectNode raw = raw();
        for (String path : new String[] {"series", "dueDate", "currency", "paymentMethod", "recipient.name",
                "recipient.taxId", "recipient.address"}) {
            setAbsent(raw, path);
        }
        array(raw, "lines").removeAll();
        array(raw, "taxBreakdown").removeAll();

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.series()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.dueDate()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.currency()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.paymentMethod()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.number().value()).isEqualTo("F-2026/001");
        assertThat(invoice.issuer().name().value()).isEqualTo("Suministros Levante SL");
        assertThat(invoice.formatIssues()).isEmpty();
    }

    @Test
    void unaSalidaBrutaVaciaSeNormalizaConTodoAusente() {
        InvoiceExtraction invoice = normalizer.normalizeInvoice(com.docintel.extraction.RawFixtures.parse("{}"));

        assertThat(invoice.number()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.lines()).isEmpty();
        assertThat(invoice.withholding().amount()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Emisor y receptor de la factura / Scenario: Partes completas
    @Test
    void partesCompletas() {
        ObjectNode raw = setValue(raw(), "issuer.name", "Suministros Levante SL");
        setValue(raw, "issuer.taxId", "B-12345674");
        setValue(raw, "issuer.address", "C/ Mayor 1, Valencia");
        setValue(raw, "recipient.name", "Talleres Norte SA");
        setValue(raw, "recipient.taxId", "A87654323");
        setAbsent(raw, "recipient.address");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.issuer().taxId().value()).isEqualTo("B12345674");
        assertThat(invoice.recipient().taxId().value()).isEqualTo("A87654323");
        assertThat(invoice.issuer().name().value()).isEqualTo("Suministros Levante SL");
        assertThat(invoice.recipient().address()).isEqualTo(ExtractedField.absent());
    }

    // Spec: extraction-schema / Requirement: Líneas de la factura / Scenario: Dos líneas en orden
    @Test
    void dosLineasEnOrden() {
        ObjectNode raw = raw();
        array(raw, "lines").removeAll()
                .add(object("description", "Tornillos M6", "quantity", "100", "unitPrice", "1,00", "amount", "100,00"))
                .add(object("description", "Tuercas M6", "quantity", "50", "unitPrice", "1,00", "amount", "50,00"));

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.lines()).hasSize(2);
        InvoiceExtraction.Line first = invoice.lines().get(0);
        assertThat(first.description().value()).isEqualTo("Tornillos M6");
        assertThat(first.quantity().value()).isEqualTo(new BigDecimal("100"));
        assertThat(first.unitPrice().value()).isEqualTo(new BigDecimal("1.00"));
        assertThat(first.amount().value()).isEqualTo(new BigDecimal("100.00"));
        InvoiceExtraction.Line second = invoice.lines().get(1);
        assertThat(second.description().value()).isEqualTo("Tuercas M6");
        assertThat(second.quantity().value()).isEqualTo(new BigDecimal("50"));
        assertThat(second.unitPrice().value()).isEqualTo(new BigDecimal("1.00"));
        assertThat(second.amount().value()).isEqualTo(new BigDecimal("50.00"));
    }

    // Spec: extraction-schema / Requirement: Líneas de la factura / Scenario: Factura sin líneas
    @Test
    void facturaSinLineas() {
        ObjectNode raw = raw();
        array(raw, "lines").removeAll();

        assertThat(normalize(raw).lines()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Impuestos de la factura / Scenario: Varios tipos de IVA
    @Test
    void variosTiposDeIva() {
        ObjectNode raw = raw();
        array(raw, "taxBreakdown").removeAll()
                .add(object("base", "100,00", "rate", "21 %", "amount", "21,00"))
                .add(object("base", "50,00", "rate", "10%", "amount", "5,00"));

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.taxBreakdown()).hasSize(2);
        assertTax(invoice.taxBreakdown().get(0), "100.00", "21", "21.00");
        assertTax(invoice.taxBreakdown().get(1), "50.00", "10", "5.00");
    }

    // Spec: extraction-schema / Requirement: Impuestos de la factura / Scenario: Retención de IRPF
    @Test
    void retencionDeIrpf() {
        ObjectNode raw = raw();
        raw.set("withholding", object("base", "150,00", "rate", "15%", "amount", "22,50"));

        InvoiceExtraction.Withholding withholding = normalize(raw).withholding();

        assertThat(withholding.base().value()).isEqualTo(new BigDecimal("150.00"));
        assertThat(withholding.rate().value()).isEqualTo(new BigDecimal("15"));
        assertThat(withholding.amount().value()).isEqualTo(new BigDecimal("22.50"));
    }

    // Spec: extraction-schema / Requirement: Impuestos de la factura / Scenario: Sin retención
    @Test
    void sinRetencion() {
        InvoiceExtraction.Withholding withholding = normalize(raw()).withholding();

        assertThat(withholding.base()).isEqualTo(ExtractedField.absent());
        assertThat(withholding.rate()).isEqualTo(ExtractedField.absent());
        assertThat(withholding.amount()).isEqualTo(ExtractedField.absent());
    }

    // Spec: extraction-schema / Requirement: Incidencias de formato / Scenario: Incidencia en una línea
    @Test
    void incidenciaEnUnaLinea() {
        ObjectNode raw = set(raw(), "lines[1].amount", "12,5,0", 1, "12,5,0");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.lines().get(1).amount()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("lines[1].amount", "12,5,0", 1, "12,5,0"));
        assertThat(invoice.lines().get(0).amount().value()).isEqualTo(new BigDecimal("100.00"));
    }

    // Spec: extraction-schema / Requirement: Incidencias de formato / Scenario: Página bruta no válida
    @Test
    void paginaBrutaNoValida() {
        ObjectNode raw = set(raw(), "number", "F-2026/001", 0, "F-2026/001");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.number()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("number", "F-2026/001", 0, "F-2026/001"));
    }

    // Spec: extraction-schema / Requirement: Incidencias de formato / Scenario: Valor bruto nulo con evidencia
    @Test
    void valorBrutoNuloConEvidencia() {
        ObjectNode raw = set(raw(), "dueDate", null, 2, "Vencimiento:");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.dueDate()).isEqualTo(new ExtractedField<LocalDate>(null, null, null));
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Mes en otro idioma
    @Test
    void mesEnOtroIdiomaEnIssueDate() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "issueDate", "27 November 2026"));

        assertThat(invoice.issueDate()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).extracting(FormatIssue::path).containsExactly("issueDate");
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Fecha inexistente
    @Test
    void fechaInexistenteEnIssueDate() {
        InvoiceExtraction invoice = normalize(set(raw(), "issueDate", "31/02/2026", 1, "Fecha: 31/02/2026"));

        assertThat(invoice.issueDate()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues())
                .containsExactly(new FormatIssue("issueDate", "31/02/2026", 1, "Fecha: 31/02/2026"));
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Año de dos dígitos
    @Test
    void anoDeDosDigitosEnIssueDate() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "issueDate", "27/11/26"));

        assertThat(invoice.issueDate()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).extracting(FormatIssue::path).containsExactly("issueDate");
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Grupo de miles con espacio mal formado
    @Test
    void grupoDeMilesConEspacioMalFormadoEnTotal() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "total", "12 50,00"));

        assertThat(invoice.total()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).extracting(FormatIssue::path).containsExactly("total");
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Importe con código de moneda pegado
    @Test
    void importeConCodigoDeMonedaPegado() {
        ObjectNode raw = setValue(raw(), "total", "181,50 EUR");
        setAbsent(raw, "currency");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.total().value()).isEqualTo(new BigDecimal("181.50"));
        assertThat(invoice.currency().value()).isNull();
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Importe con texto no monetario
    @Test
    void importeConTextoNoMonetarioEnTotal() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "total", "181,50 aprox."));

        assertThat(invoice.total()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).extracting(FormatIssue::path).containsExactly("total");
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Separador único ambiguo
    @Test
    void separadorUnicoAmbiguoEnTotal() {
        InvoiceExtraction invoice = normalize(set(raw(), "total", "1.250", 1, "TOTAL 1.250"));

        assertThat(invoice.total()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("total", "1.250", 1, "TOTAL 1.250"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Grupo de miles mal formado
    @Test
    void grupoDeMilesMalFormadoEnTaxableBase() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "taxableBase", "1.25,50"));

        assertThat(invoice.taxableBase()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).extracting(FormatIssue::path).containsExactly("taxableBase");
    }

    // Spec: extraction-schema / Requirement: Normalización de porcentajes / Scenario: Porcentaje no numérico
    @Test
    void porcentajeNoNumericoEnTaxBreakdown() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "taxBreakdown[0].rate", "exento"));

        assertThat(invoice.taxBreakdown().get(0).rate()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).extracting(FormatIssue::path).containsExactly("taxBreakdown[0].rate");
    }

    // Spec: extraction-schema / Requirement: Normalización de la moneda / Scenario: Símbolo ambiguo
    @Test
    void simboloAmbiguoEnCurrency() {
        InvoiceExtraction invoice = normalize(set(raw(), "currency", "$", 1, "$"));

        assertThat(invoice.currency()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("currency", "$", 1, "$"));
    }

    // Spec: extraction-schema / Requirement: Normalización de la moneda / Scenario: Código inexistente
    @Test
    void codigoInexistenteEnCurrency() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "currency", "EUX"));

        assertThat(invoice.currency()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).extracting(FormatIssue::path).containsExactly("currency");
    }

    // Spec: extraction-schema / Requirement: Normalización de la moneda / Scenario: Moneda no consta
    @Test
    void monedaNoConsta() {
        InvoiceExtraction invoice = normalize(setAbsent(raw(), "currency"));

        assertThat(invoice.currency().value()).isNull();
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: Identificador extranjero se conserva
    @Test
    void identificadorExtranjeroSeConservaSinIncidencia() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "recipient.taxId", "FR12345678901"));

        assertThat(invoice.recipient().taxId().value()).isEqualTo("FR12345678901");
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: NIF con control incorrecto se conserva
    @Test
    void nifConControlIncorrectoSeConservaSinIncidencia() {
        InvoiceExtraction invoice = normalize(setValue(raw(), "issuer.taxId", "B12345678"));

        assertThat(invoice.issuer().taxId().value()).isEqualTo("B12345678");
        assertThat(invoice.formatIssues()).isEmpty();
    }

    @Test
    void unValorQueNoEsTextoEsIncidenciaDeFormato() {
        ObjectNode raw = raw();
        ((ObjectNode) raw.get("total")).put("value", 181.5);

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.total()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("total", "181.5", 1, "TOTAL 181,50"));
    }

    // --- Texto en blanco equivale a campo ausente ---

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Número de factura vacío con evidencia
    @Test
    void numeroDeFacturaVacioConEvidencia() {
        InvoiceExtraction invoice = normalize(set(raw(), "number", "", 1, "Factura nº"));

        assertThat(invoice.number()).isEqualTo(new ExtractedField<String>(null, null, null));
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Número de factura con solo espacios
    @Test
    void numeroDeFacturaConSoloEspacios() {
        InvoiceExtraction invoice = normalize(set(raw(), "number", "   ", 1, "FACTURA Nº F-2026/001"));

        assertThat(invoice.number()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Espacio y tabulador en un campo opcional
    @Test
    void espacioYTabuladorEnUnCampoOpcional() {
        InvoiceExtraction invoice = normalize(set(raw(), "series", " \t", 1, "Serie:"));

        assertThat(invoice.series()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Solo espacios duros
    @Test
    void soloEspaciosDuros() {
        InvoiceExtraction invoice = normalize(set(raw(), "paymentMethod", "\u00A0\u202F", 1, "Forma de pago:"));

        assertThat(invoice.paymentMethod()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Campos de fecha, importe, porcentaje y moneda en blanco
    @Test
    void camposDeFechaImportePorcentajeYMonedaEnBlanco() {
        ObjectNode raw = set(raw(), "issueDate", "", 1, "Fecha:");
        set(raw, "total", "   ", 1, "TOTAL");
        set(raw, "taxBreakdown[0].rate", " \t", 1, "IVA");
        set(raw, "currency", "\u00A0", 1, "Moneda:");
        setValue(raw, "taxableBase", "150,00");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.issueDate()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.total()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.taxBreakdown().get(0).rate()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.currency()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
        assertThat(invoice.taxableBase().value()).isEqualTo(new BigDecimal("150.00"));
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Valor en blanco con página no válida
    @Test
    void valorEnBlancoConPaginaCero() {
        InvoiceExtraction invoice = normalize(set(raw(), "number", "  ", 0, "Factura nº"));

        assertThat(invoice.number()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Valor en blanco con página no válida
    @Test
    void valorEnBlancoConPaginaNoEnteraYCitaNoTextual() {
        ObjectNode raw = raw();
        ObjectNode number = raw.putObject("number");
        number.put("value", "");
        number.put("page", "x");
        number.put("quote", 5);

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.number()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Texto con contenido se conserva sin recortar
    @Test
    void textoConContenidoSeConservaSinRecortar() {
        InvoiceExtraction invoice = normalize(
                set(raw(), "issuer.name", " Empresa Ejemplo SL ", 1, "Empresa Ejemplo SL"));

        assertThat(invoice.issuer().name())
                .isEqualTo(new ExtractedField<>(" Empresa Ejemplo SL ", 1, "Empresa Ejemplo SL"));
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Importe con contenido no numérico sigue siendo incidencia
    @Test
    void importeConContenidoNoNumericoSigueSiendoIncidencia() {
        InvoiceExtraction invoice = normalize(set(raw(), "total", " - ", 1, "TOTAL -"));

        assertThat(invoice.total()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("total", " - ", 1, "TOTAL -"));
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente
    @Test
    void losEspaciosDeCifraYDeAnchuraCeroNoCuentanComoBlanco() {
        ObjectNode raw = set(raw(), "series", "\u200B", 1, "Serie:");
        set(raw, "total", "\u2007", 1, "TOTAL");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.series()).isEqualTo(new ExtractedField<>("\u200B", 1, "Serie:"));
        assertThat(invoice.total()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("total", "\u2007", 1, "TOTAL"));
    }

    // Spec: extraction-schema / Requirement: Incidencias de formato / Scenario: Campo bruto que no es un objeto
    @Test
    void campoBrutoQueNoEsUnObjeto() {
        ObjectNode raw = raw();
        raw.put("number", "");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.number()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("number", "\"\"", null, null));
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: NIF en blanco desde el origen
    @Test
    void nifEnBlancoDesdeElOrigen() {
        InvoiceExtraction invoice = normalize(set(raw(), "issuer.taxId", "  ", 1, "NIF"));

        assertThat(invoice.issuer().taxId()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: NIF reducido al prefijo de país
    @Test
    void nifReducidoAlPrefijoDePais() {
        InvoiceExtraction invoice = normalize(set(raw(), "issuer.taxId", "ES", 1, "NIF ES"));

        assertThat(invoice.issuer().taxId()).isEqualTo(ExtractedField.absent());
        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("issuer.taxId", "ES", 1, "NIF ES"));
    }

    private static void assertTax(InvoiceExtraction.TaxEntry entry, String base, String rate, String amount) {
        assertThat(entry.base().value()).isEqualTo(new BigDecimal(base));
        assertThat(entry.rate().value()).isEqualTo(new BigDecimal(rate));
        assertThat(entry.amount().value()).isEqualTo(new BigDecimal(amount));
    }

    // Spec: extraction-schema / Requirement: Incidencias de formato
    @Test
    void unElementoDeLineaQueNoEsObjetoEsIncidenciaDeFormato() {
        ObjectNode raw = raw();
        array(raw, "lines").add("basura");

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.formatIssues()).containsExactly(new FormatIssue("lines[2]", "\"basura\"", null, null));
        assertThat(invoice.lines()).hasSize(3);
        assertThat(invoice.lines().get(0).amount().value()).isEqualTo(new BigDecimal("100.00"));
        assertThat(invoice.lines().get(2).amount()).isEqualTo(ExtractedField.absent());
    }

    // Spec: extraction-schema / Requirement: Incidencias de formato
    @Test
    void unaParteOUnaRetencionQueNoEsObjetoEsIncidenciaDeFormato() {
        ObjectNode raw = raw();
        raw.put("issuer", "Suministros Levante SL");
        raw.put("withholding", 0);
        array(raw, "taxBreakdown").add(21);

        InvoiceExtraction invoice = normalize(raw);

        assertThat(invoice.formatIssues()).containsExactly(
                new FormatIssue("issuer", "\"Suministros Levante SL\"", null, null),
                new FormatIssue("taxBreakdown[1]", "21", null, null),
                new FormatIssue("withholding", "0", null, null));
        assertThat(invoice.issuer().name()).isEqualTo(ExtractedField.absent());
    }
}
