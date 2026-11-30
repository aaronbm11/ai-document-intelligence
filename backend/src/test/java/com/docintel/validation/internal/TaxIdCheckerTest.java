package com.docintel.validation.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TaxIdCheckerTest {

    // Spec: field-validation / Requirement: Identificador fiscal con control válido
    // Spec: field-validation / Requirement: Letras y carácter de control del CIF
    @ParameterizedTest
    @ValueSource(strings = {"B12345674", "A87654323", "Q2826000H", "J12345674", "J1234567D", "12345678Z", "X1234567L"})
    void identificadoresValidos(String taxId) {
        assertThat(TaxIdChecker.isValid(taxId)).isTrue();
    }

    // Spec: field-validation / Requirement: Identificador fiscal con control válido
    // Spec: field-validation / Requirement: Letras y carácter de control del CIF
    @ParameterizedTest
    @ValueSource(strings = {"B12345678", "Q28260008", "I12345674", "12345678A", "FR12345678901", "B1234567A",
            "X1234567Z", "1234567Z", "", "B1234567"})
    void identificadoresNoValidos(String taxId) {
        assertThat(TaxIdChecker.isValid(taxId)).isFalse();
    }
}
