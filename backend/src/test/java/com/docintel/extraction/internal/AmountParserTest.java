package com.docintel.extraction.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Escenarios de «Normalización de importes y cantidades» a nivel de parser. Los valores se comparan con
 * {@code isEqualTo(new BigDecimal(...))}, que exige también la escala exacta.
 */
class AmountParserTest {

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Formato español con miles
    @Test
    void formatoEspanolConMiles() {
        assertThat(AmountParser.parse("1.250,50")).contains(new BigDecimal("1250.50"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Formato anglosajón con miles
    @Test
    void formatoAnglosajonConMiles() {
        assertThat(AmountParser.parse("1,250.50")).contains(new BigDecimal("1250.50"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Espacio como separador de miles y símbolo de euro
    @Test
    void espacioComoSeparadorDeMilesYSimboloDeEuro() {
        assertThat(AmountParser.parse("1 250,50 €")).contains(new BigDecimal("1250.50"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Espacio como único separador
    @Test
    void espacioComoUnicoSeparador() {
        assertThat(AmountParser.parse("1 250")).contains(new BigDecimal("1250"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Espacio duro como separador de miles
    @Test
    void espacioDuroComoSeparadorDeMiles() {
        assertThat(AmountParser.parse("1 250,50")).contains(new BigDecimal("1250.50"));
        assertThat(AmountParser.parse("1 250,50")).contains(new BigDecimal("1250.50"));
    }

    @Test
    void espacioComoMilesConSeparadorUnicoDecimal() {
        assertThat(AmountParser.parse("1 250,500")).contains(new BigDecimal("1250.500"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Grupo de miles con espacio mal formado
    @Test
    void grupoDeMilesConEspacioMalFormado() {
        assertThat(AmountParser.parse("12 50,00")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Importe con código de moneda pegado
    @Test
    void importeConCodigoDeMonedaPegado() {
        assertThat(AmountParser.parse("181,50 EUR")).contains(new BigDecimal("181.50"));
        assertThat(AmountParser.parse("EUR 181,50")).contains(new BigDecimal("181.50"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Importe con símbolo de euro pegado
    @Test
    void importeConSimboloDeEuroPegado() {
        assertThat(AmountParser.parse("181,50€")).contains(new BigDecimal("181.50"));
        assertThat(AmountParser.parse("€181,50")).contains(new BigDecimal("181.50"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Importe con texto no monetario
    @Test
    void importeConTextoNoMonetario() {
        assertThat(AmountParser.parse("181,50 aprox.")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Varios separadores de miles
    @Test
    void variosSeparadoresDeMiles() {
        assertThat(AmountParser.parse("1.250.000")).contains(new BigDecimal("1250000"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Coma decimal sin miles
    @Test
    void comaDecimalSinMiles() {
        assertThat(AmountParser.parse("2,5")).contains(new BigDecimal("2.5"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Precio con tres decimales y parte entera cero
    @Test
    void precioConTresDecimalesYParteEnteraCero() {
        assertThat(AmountParser.parse("0,125")).contains(new BigDecimal("0.125"));
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Separador único ambiguo
    @ParameterizedTest
    @ValueSource(strings = {"1.250", "1,250"})
    void separadorUnicoAmbiguo(String text) {
        assertThat(AmountParser.parse(text)).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Grupo de miles mal formado
    @Test
    void grupoDeMilesMalFormado() {
        assertThat(AmountParser.parse("1.25,50")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de importes y cantidades / Scenario: Importe negativo
    @Test
    void importeNegativo() {
        assertThat(AmountParser.parse("-50,00")).contains(new BigDecimal("-50.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1 250.000,00", "12,5,0", "", "abc", "1,250.000.5", "1.250,", "--5", "181,50 XYZ"})
    void otrosFormatosNoValidos(String text) {
        assertThat(AmountParser.parse(text)).isEmpty();
    }

    @Test
    void sinSeparadores() {
        assertThat(AmountParser.parse("100")).contains(new BigDecimal("100"));
        assertThat(AmountParser.parse("1250.50")).contains(new BigDecimal("1250.50"));
    }
}
