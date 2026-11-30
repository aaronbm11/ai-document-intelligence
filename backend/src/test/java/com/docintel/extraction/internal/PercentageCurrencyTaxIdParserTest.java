package com.docintel.extraction.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Escenarios de porcentajes, moneda e identificadores fiscales a nivel de parser. */
class PercentageCurrencyTaxIdParserTest {

    // Spec: extraction-schema / Requirement: Normalización de porcentajes / Scenario: Porcentaje con símbolo y espacio
    @Test
    void porcentajeConSimboloYEspacio() {
        assertThat(PercentageParser.parse("21 %")).contains(new BigDecimal("21"));
    }

    // Spec: extraction-schema / Requirement: Normalización de porcentajes / Scenario: Porcentaje con decimales
    @Test
    void porcentajeConDecimales() {
        assertThat(PercentageParser.parse("5,2%")).contains(new BigDecimal("5.2"));
    }

    // Spec: extraction-schema / Requirement: Normalización de porcentajes / Scenario: Porcentaje no numérico
    @Test
    void porcentajeNoNumerico() {
        assertThat(PercentageParser.parse("exento")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de la moneda / Scenario: Código en minúsculas
    @Test
    void codigoEnMinusculas() {
        assertThat(CurrencyParser.parse("eur")).contains("EUR");
    }

    // Spec: extraction-schema / Requirement: Normalización de la moneda / Scenario: Símbolo del euro
    @Test
    void simboloDelEuro() {
        assertThat(CurrencyParser.parse("€")).contains("EUR");
    }

    // Spec: extraction-schema / Requirement: Normalización de la moneda / Scenario: Símbolo ambiguo
    @Test
    void simboloAmbiguo() {
        assertThat(CurrencyParser.parse("$")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de la moneda / Scenario: Código inexistente
    @Test
    void codigoInexistente() {
        assertThat(CurrencyParser.parse("EUX")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: NIF con guion y minúsculas
    @Test
    void nifConGuionYMinusculas() {
        assertThat(TaxIdNormalizer.normalize("b-1234.567 4")).contains("B12345674");
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: NIF-IVA con prefijo ES
    @Test
    void nifIvaConPrefijoEs() {
        assertThat(TaxIdNormalizer.normalize("ESB12345674")).contains("B12345674");
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: Prefijo ES con espacio y minúsculas
    @Test
    void prefijoEsConEspacioYMinusculas() {
        assertThat(TaxIdNormalizer.normalize("es 12345678-z")).contains("12345678Z");
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: Identificador extranjero se conserva
    @Test
    void identificadorExtranjeroSeConserva() {
        assertThat(TaxIdNormalizer.normalize("FR12345678901")).contains("FR12345678901");
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: NIF con control incorrecto se conserva
    @Test
    void nifConControlIncorrectoSeConserva() {
        assertThat(TaxIdNormalizer.normalize("B12345678")).contains("B12345678");
    }
}
