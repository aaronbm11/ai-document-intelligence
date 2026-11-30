package com.docintel.validation;

import static com.docintel.extraction.RawFixtures.setAbsent;
import static com.docintel.extraction.RawFixtures.setValue;
import static com.docintel.validation.FindingCode.NIF_INVALIDO;
import static com.docintel.validation.Severity.ERROR;
import static com.docintel.validation.ValidationFixtures.deliveryNote;
import static com.docintel.validation.ValidationFixtures.findingsAt;
import static com.docintel.validation.ValidationFixtures.invoice;
import static com.docintel.validation.ValidationFixtures.validateDeliveryNote;
import static com.docintel.validation.ValidationFixtures.validateInvoice;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Escenarios de identificadores fiscales sobre los validadores completos. */
class TaxIdValidationTest {

    private static void assertNifInvalid(ValidationReport report, String path) {
        assertThat(findingsAt(report, path)).singleElement().satisfies(f -> {
            assertThat(f.code()).isEqualTo(NIF_INVALIDO);
            assertThat(f.severity()).isEqualTo(ERROR);
        });
    }

    private static void assertNoNifFinding(ValidationReport report, String path) {
        assertThat(findingsAt(report, path)).noneSatisfy(f -> assertThat(f.code()).isEqualTo(NIF_INVALIDO));
    }

    // Spec: field-validation / Requirement: Identificador fiscal con control válido / Scenario: CIF con dígito de control válido
    @Test
    void cifConDigitoDeControlValido() {
        assertNoNifFinding(validateInvoice(setValue(invoice(), "issuer.taxId", "B12345674")), "issuer.taxId");
    }

    // Spec: field-validation / Requirement: Identificador fiscal con control válido / Scenario: CIF con dígito de control incorrecto
    @Test
    void cifConDigitoDeControlIncorrecto() {
        assertNifInvalid(validateInvoice(setValue(invoice(), "issuer.taxId", "B12345678")), "issuer.taxId");
    }

    // Spec: field-validation / Requirement: Identificador fiscal con control válido / Scenario: DNI válido e inválido
    @Test
    void dniValidoEInvalido() {
        var raw = setValue(deliveryNote(), "supplier.taxId", "12345678Z");
        setValue(raw, "customer.taxId", "12345678A");

        ValidationReport report = validateDeliveryNote(raw);

        assertNoNifFinding(report, "supplier.taxId");
        assertNifInvalid(report, "customer.taxId");
    }

    // Spec: field-validation / Requirement: Identificador fiscal con control válido / Scenario: NIE válido
    @Test
    void nieValido() {
        assertNoNifFinding(validateInvoice(setValue(invoice(), "recipient.taxId", "X1234567L")), "recipient.taxId");
    }

    // Spec: field-validation / Requirement: Identificador fiscal con control válido / Scenario: Formato no reconocido
    @Test
    void formatoNoReconocido() {
        assertNifInvalid(validateInvoice(setValue(invoice(), "recipient.taxId", "FR12345678901")), "recipient.taxId");
    }

    // Spec: field-validation / Requirement: Identificador fiscal con control válido / Scenario: NIF de cliente ausente
    @Test
    void nifDeClienteAusente() {
        assertThat(findingsAt(validateDeliveryNote(setAbsent(deliveryNote(), "customer.taxId")), "customer.taxId"))
                .isEmpty();
    }

    // Spec: field-validation / Requirement: Letras y carácter de control del CIF / Scenario: CIF con letra inicial no admitida
    @Test
    void cifConLetraInicialNoAdmitida() {
        assertNifInvalid(validateInvoice(setValue(invoice(), "recipient.taxId", "I12345674")), "recipient.taxId");
    }

    // Spec: field-validation / Requirement: Letras y carácter de control del CIF / Scenario: CIF con letra de control válida
    @Test
    void cifConLetraDeControlValida() {
        assertNoNifFinding(validateInvoice(setValue(invoice(), "recipient.taxId", "Q2826000H")), "recipient.taxId");
    }

    // Spec: field-validation / Requirement: Letras y carácter de control del CIF / Scenario: CIF que exige letra con dígito
    @Test
    void cifQueExigeLetraConDigito() {
        assertNifInvalid(validateInvoice(setValue(invoice(), "recipient.taxId", "Q28260008")), "recipient.taxId");
    }

    // Spec: field-validation / Requirement: Letras y carácter de control del CIF / Scenario: Letra de organización que admite ambos
    @Test
    void letraDeOrganizacionQueAdmiteAmbos() {
        ValidationReport invoiceReport = validateInvoice(setValue(invoice(), "recipient.taxId", "J12345674"));
        ValidationReport noteReport = validateDeliveryNote(setValue(deliveryNote(), "customer.taxId", "J1234567D"));

        assertNoNifFinding(invoiceReport, "recipient.taxId");
        assertNoNifFinding(noteReport, "customer.taxId");
    }
}
