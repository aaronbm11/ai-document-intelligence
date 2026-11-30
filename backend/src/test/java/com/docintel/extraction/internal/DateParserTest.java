package com.docintel.extraction.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Escenarios de «Normalización de fechas» a nivel de parser; los de incidencia en campo se prueban también en el normalizador. */
class DateParserTest {

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Fecha con barras
    @Test
    void fechaConBarras() {
        assertThat(DateParser.parse("27/11/2026")).contains(LocalDate.of(2026, 11, 27));
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Fecha con un dígito y guiones
    @Test
    void fechaConUnDigitoYGuiones() {
        assertThat(DateParser.parse("3-1-2026")).contains(LocalDate.of(2026, 1, 3));
    }

    @Test
    void fechaConPuntos() {
        assertThat(DateParser.parse("27.11.2026")).contains(LocalDate.of(2026, 11, 27));
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Fecha ya en ISO
    @Test
    void fechaYaEnIso() {
        assertThat(DateParser.parse("2026-11-27")).contains(LocalDate.of(2026, 11, 27));
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Fecha con el mes en texto
    @Test
    void fechaConElMesEnTexto() {
        assertThat(DateParser.parse("27 de noviembre de 2026")).contains(LocalDate.of(2026, 11, 27));
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Fecha con el mes en texto y mayúsculas
    @Test
    void fechaConElMesEnTextoYMayusculas() {
        assertThat(DateParser.parse("3 de MARZO de 2026")).contains(LocalDate.of(2026, 3, 3));
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Mes en otro idioma
    @Test
    void mesEnOtroIdiomaNoSeNormaliza() {
        assertThat(DateParser.parse("27 November 2026")).isEmpty();
        assertThat(DateParser.parse("27 de November de 2026")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Fecha inexistente
    @Test
    void fechaInexistenteNoSeNormaliza() {
        assertThat(DateParser.parse("31/02/2026")).isEmpty();
        assertThat(DateParser.parse("31 de febrero de 2026")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas / Scenario: Año de dos dígitos
    @Test
    void anoDeDosDigitosNoSeNormaliza() {
        assertThat(DateParser.parse("27/11/26")).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de fechas
    @Test
    void ignoraEspaciosExterioresIncluidosLosDuros() {
        assertThat(DateParser.parse(" 27/11/2026")).contains(LocalDate.of(2026, 11, 27));
        assertThat(DateParser.parse("\u00A027/11/2026\u202F")).contains(LocalDate.of(2026, 11, 27));
    }
}
