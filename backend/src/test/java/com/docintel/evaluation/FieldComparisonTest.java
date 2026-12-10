package com.docintel.evaluation;

import static com.docintel.evaluation.FieldResult.CORRECTO;
import static com.docintel.evaluation.FieldResult.DISTINTO;
import static com.docintel.evaluation.FieldResult.INVENTADO;
import static com.docintel.evaluation.FieldResult.OMITIDO;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.ExtractionResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Reglas de comparación de un campo. */
class FieldComparisonTest {

    // Spec: model-evaluation / Requirement: Resultado de la comparación de un campo / Scenario: Ausencias
    @Test
    void ausencias() {
        assertThat(FieldComparison.compare("dueDate", null, null)).isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("series", null, "A")).isEqualTo(INVENTADO);
        assertThat(FieldComparison.compare("dueDate", LocalDate.parse("2026-04-01"), null)).isEqualTo(OMITIDO);
    }

    // Spec: model-evaluation / Requirement: Reglas de comparación por clase de campo / Scenario: Importes con distinta escala
    @Test
    void importesConDistintaEscala() {
        assertThat(FieldComparison.compare("total", new BigDecimal("181.50"), new BigDecimal("181.5")))
                .isEqualTo(CORRECTO);
    }

    // Spec: model-evaluation / Requirement: Reglas de comparación por clase de campo / Scenario: Importe distinto
    @Test
    void importeDistinto() {
        assertThat(FieldComparison.compare("total", new BigDecimal("181.50"), new BigDecimal("180.00")))
                .isEqualTo(DISTINTO);
    }

    // Spec: model-evaluation / Requirement: Reglas de comparación por clase de campo / Scenario: Identificadores fiscales normalizados
    @Test
    void identificadoresFiscalesNormalizados() {
        assertThat(FieldComparison.compare("issuer.taxId", "B12345674", "b-1234.5674")).isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("issuer.taxId", "B12345674", "ESB12345674")).isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("issuer.taxId", "B12345674", "B12345678")).isEqualTo(DISTINTO);
    }

    // Spec: model-evaluation / Requirement: Reglas de comparación por clase de campo / Scenario: Fechas
    @Test
    void fechas() {
        LocalDate expected = LocalDate.parse("2026-03-02");
        assertThat(FieldComparison.compare("issueDate", expected, LocalDate.parse("2026-03-02"))).isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("issueDate", expected, LocalDate.parse("2026-02-03"))).isEqualTo(DISTINTO);
    }

    // Spec: model-evaluation / Requirement: Reglas de comparación por clase de campo / Scenario: Moneda y firma
    @Test
    void monedaYFirma() {
        assertThat(FieldComparison.compare("currency", "EUR", "eur")).isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("receiptSignaturePresent", Boolean.TRUE, null)).isEqualTo(OMITIDO);
    }

    @Test
    void enterosPorIgualdad() {
        assertThat(FieldComparison.compare("packageCount", 4, 4)).isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("packageCount", 4, 5)).isEqualTo(DISTINTO);
    }

    // Spec: model-evaluation / Requirement: Reglas de comparación de textos / Scenario: Textos con espacios y mayúsculas
    @Test
    void textosConEspaciosYMayusculas() {
        String expected = "Suministros Levante SL";
        assertThat(FieldComparison.compare("issuer.name", expected, "  SUMINISTROS Levante\n SL ")).isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("issuer.name", expected, "Suministros Levante S.L.")).isEqualTo(DISTINTO);
        assertThat(FieldComparison.compare("issuer.name", expected, "Suministros Lévante SL")).isEqualTo(DISTINTO);
        assertThat(FieldComparison.compare("issuer.name", expected, "Suministros Levante SL"))
                .isEqualTo(CORRECTO);
        // NFC: la «é» descompuesta (e + acento combinante) es la misma que la compuesta.
        assertThat(FieldComparison.compare("issuer.name", "Lévante", "Lévante")).isEqualTo(CORRECTO);
    }

    // Spec: model-evaluation / Requirement: Reglas de comparación de textos / Scenario: Direcciones con coma o salto de línea
    @Test
    void direccionesConComaOSaltoDeLinea() {
        String expected = "C/ Mayor 1, 46001 Valencia";
        assertThat(FieldComparison.compare("issuer.address", expected, "C/ Mayor 1\n46001 Valencia"))
                .isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("issuer.address", expected, "C/ Mayor 1, 46002 Valencia"))
                .isEqualTo(DISTINTO);
        assertThat(FieldComparison.compare("deliveryAddress", expected, "C/ Mayor 1 46001 Valencia"))
                .isEqualTo(CORRECTO);
        assertThat(FieldComparison.compare("issuer.name", "Talleres, Norte SA", "Talleres Norte SA"))
                .isEqualTo(DISTINTO);
    }

    // Spec: model-evaluation / Requirement: Resultado de la comparación de un campo / Scenario: Sin extracción del tipo esperado
    @Test
    void sinExtraccionDelTipoEsperado() {
        ExtractionResult invoice = RepoLabels.extraction("inv-01");

        assertThat(FieldComparison.compareHeader(invoice, null).values())
                .hasSize(17).containsOnly(FieldResult.SIN_EXTRACCION);
        assertThat(FieldComparison.compareHeader(invoice, RepoLabels.extraction("dn-01")).values())
                .hasSize(17).containsOnly(FieldResult.SIN_EXTRACCION);
        assertThat(FieldComparison.compareHeader(invoice, invoice).values()).containsOnly(CORRECTO);
    }

    // Spec: model-evaluation / Requirement: Campos de cabecera evaluados / Scenario: Campos de una factura y de un albarán
    @Test
    void camposDeUnaFacturaYDeUnAlbaran() {
        assertThat(FieldComparison.headerFields(RepoLabels.extraction("inv-01")).keySet()).containsExactly("number",
                "series", "issueDate", "dueDate", "taxableBase", "total", "currency", "paymentMethod", "issuer.name",
                "issuer.taxId", "issuer.address", "recipient.name", "recipient.taxId", "recipient.address",
                "withholding.base", "withholding.rate", "withholding.amount");
        assertThat(FieldComparison.headerFields(RepoLabels.extraction("dn-01")).keySet()).containsExactly("number",
                "date", "deliveryAddress", "orderReference", "relatedInvoiceNumber", "carrier", "packageCount",
                "totalWeight", "weightUnit", "receiptSignaturePresent", "total", "currency", "supplier.name",
                "supplier.taxId", "customer.name", "customer.taxId");
    }
}
