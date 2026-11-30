package com.docintel.extraction.internal;

import static com.docintel.extraction.RawFixtures.DELIVERY_NOTE_ALB_0457;
import static com.docintel.extraction.RawFixtures.array;
import static com.docintel.extraction.RawFixtures.load;
import static com.docintel.extraction.RawFixtures.object;
import static com.docintel.extraction.RawFixtures.set;
import static com.docintel.extraction.RawFixtures.setAbsent;
import static com.docintel.extraction.RawFixtures.setValue;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.FormatIssue;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class DeliveryNoteNormalizerTest {

    private final RawExtractionNormalizer normalizer = new RawExtractionNormalizer();

    private static ObjectNode raw() {
        return load(DELIVERY_NOTE_ALB_0457);
    }

    private DeliveryNoteExtraction normalize(ObjectNode raw) {
        return normalizer.normalizeDeliveryNote(raw);
    }

    // Spec: extraction-schema / Requirement: Campos de cabecera del albarán / Scenario: Cabecera completa del albarán
    @Test
    void cabeceraCompletaDelAlbaran() {
        ObjectNode raw = setValue(raw(), "number", "ALB-0457");
        setValue(raw, "date", "03/11/2026");
        setValue(raw, "orderReference", "PED-88");
        setValue(raw, "relatedInvoiceNumber", "F-2026/001");
        setValue(raw, "carrier", "Transportes Rápidos SL");
        setValue(raw, "packageCount", "3");
        setValue(raw, "totalWeight", "12,5");
        setValue(raw, "weightUnit", "kg");
        set(raw, "receiptSignaturePresent", true, 1, "Recibí conforme");

        DeliveryNoteExtraction note = normalize(raw);

        assertThat(note.date().value()).isEqualTo(LocalDate.of(2026, 11, 3));
        assertThat(note.packageCount().value()).isEqualTo(3);
        assertThat(note.totalWeight().value()).isEqualTo(new BigDecimal("12.5"));
        assertThat(note.weightUnit().value()).isEqualTo("kg");
        assertThat(note.receiptSignaturePresent().value()).isTrue();
        assertThat(note.number().value()).isEqualTo("ALB-0457");
        assertThat(note.orderReference().value()).isEqualTo("PED-88");
        assertThat(note.relatedInvoiceNumber().value()).isEqualTo("F-2026/001");
        assertThat(note.carrier().value()).isEqualTo("Transportes Rápidos SL");
        assertThat(note.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Campos de cabecera del albarán / Scenario: Número de bultos no entero
    @Test
    void numeroDeBultosNoEntero() {
        DeliveryNoteExtraction note = normalize(setValue(raw(), "packageCount", "2,5"));

        assertThat(note.packageCount()).isEqualTo(ExtractedField.absent());
        assertThat(note.formatIssues()).containsExactly(new FormatIssue("packageCount", "2,5", 1, "2,5"));
    }

    // Spec: extraction-schema / Requirement: Firma de recepción solo afirmativa / Scenario: Firma presente con cita
    @Test
    void firmaPresenteConCita() {
        DeliveryNoteExtraction note = normalize(set(raw(), "receiptSignaturePresent", true, 1, "Recibí conforme"));

        assertThat(note.receiptSignaturePresent()).isEqualTo(new ExtractedField<>(true, 1, "Recibí conforme"));
    }

    // Spec: extraction-schema / Requirement: Firma de recepción solo afirmativa / Scenario: Firma sin información
    @Test
    void firmaSinInformacion() {
        DeliveryNoteExtraction note = normalize(setAbsent(raw(), "receiptSignaturePresent"));

        assertThat(note.receiptSignaturePresent()).isEqualTo(ExtractedField.absent());
        assertThat(note.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Firma de recepción solo afirmativa / Scenario: El extractor entrega false
    @Test
    void elExtractorEntregaFalse() {
        DeliveryNoteExtraction note = normalize(set(raw(), "receiptSignaturePresent", false, 1, "Firma:"));

        assertThat(note.receiptSignaturePresent()).isEqualTo(ExtractedField.absent());
        assertThat(note.formatIssues())
                .containsExactly(new FormatIssue("receiptSignaturePresent", "false", 1, "Firma:"));
    }

    @Test
    void firmaConTextoEnLugarDeBooleanoEsIncidencia() {
        DeliveryNoteExtraction note = normalize(set(raw(), "receiptSignaturePresent", "sí", 1, "Firma:"));

        assertThat(note.receiptSignaturePresent()).isEqualTo(ExtractedField.absent());
        assertThat(note.formatIssues()).extracting(FormatIssue::path).containsExactly("receiptSignaturePresent");
    }

    // Spec: extraction-schema / Requirement: Proveedor y cliente del albarán / Scenario: Cliente sin NIF
    @Test
    void clienteSinNif() {
        ObjectNode raw = setValue(raw(), "supplier.name", "Suministros Levante SL");
        setValue(raw, "supplier.taxId", "B12345674");
        setValue(raw, "customer.name", "Obra C/ Sol 4");
        setAbsent(raw, "customer.taxId");

        DeliveryNoteExtraction note = normalize(raw);

        assertThat(note.customer().name().value()).isEqualTo("Obra C/ Sol 4");
        assertThat(note.customer().taxId()).isEqualTo(ExtractedField.absent());
        assertThat(note.supplier().taxId().value()).isEqualTo("B12345674");
    }

    // Spec: extraction-schema / Requirement: Líneas del albarán / Scenario: Albarán no valorado
    @Test
    void albaranNoValorado() {
        ObjectNode raw = raw();
        array(raw, "lines").removeAll().add(object("articleCode", "TM6", "description", "Tornillos M6",
                "quantity", "100", "unit", "ud", "unitPrice", null, "amount", null));

        DeliveryNoteExtraction note = normalize(raw);

        assertThat(note.lines().get(0).quantity().value()).isEqualTo(new BigDecimal("100"));
        assertThat(note.lines().get(0).unitPrice()).isEqualTo(ExtractedField.absent());
        assertThat(note.lines().get(0).amount()).isEqualTo(ExtractedField.absent());
        assertThat(note.isValued()).isFalse();
    }

    // Spec: extraction-schema / Requirement: Líneas del albarán / Scenario: Albarán valorado
    @Test
    void albaranValorado() {
        ObjectNode raw = raw();
        array(raw, "lines").removeAll().add(object("articleCode", null, "description", "Cemento 25 kg",
                "quantity", "10", "unit", null, "unitPrice", "4,50", "amount", "45,00"));

        DeliveryNoteExtraction note = normalize(raw);

        assertThat(note.lines().get(0).amount().value()).isEqualTo(new BigDecimal("45.00"));
        assertThat(note.isValued()).isTrue();
    }

    @Test
    void albaranValoradoSoloConPrecioUnitario() {
        ObjectNode raw = raw();
        array(raw, "lines").removeAll().add(object("description", "Cemento 25 kg", "quantity", "10",
                "unitPrice", "4,50", "amount", null));

        assertThat(normalize(raw).isValued()).isTrue();
    }

    @Test
    void laRutaDeIncidenciaDeUnaLineaDeAlbaranLlevaElIndice() {
        DeliveryNoteExtraction note = normalize(setValue(raw(), "lines[0].quantity", "cien"));

        assertThat(note.formatIssues()).containsExactly(new FormatIssue("lines[0].quantity", "cien", 1, "cien"));
    }

    // Spec: extraction-schema / Requirement: Incidencias de formato
    @Test
    void unaParteDelAlbaranQueNoEsObjetoEsIncidenciaDeFormato() {
        ObjectNode raw = raw();
        raw.put("customer", "Obra C/ Sol 4");

        DeliveryNoteExtraction note = normalize(raw);

        assertThat(note.formatIssues()).containsExactly(new FormatIssue("customer", "\"Obra C/ Sol 4\"", null, null));
        assertThat(note.customer().name()).isEqualTo(ExtractedField.absent());
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Campos del albarán en blanco
    @Test
    void camposDelAlbaranEnBlanco() {
        ObjectNode raw = set(raw(), "carrier", "  ", 1, "Transportista:");
        set(raw, "lines[0].quantity", "", 1, "Cant.");
        set(raw, "packageCount", "\t", 1, "Bultos:");

        DeliveryNoteExtraction note = normalize(raw);

        assertThat(note.carrier()).isEqualTo(ExtractedField.absent());
        assertThat(note.lines().get(0).quantity()).isEqualTo(ExtractedField.absent());
        assertThat(note.packageCount()).isEqualTo(ExtractedField.absent());
        assertThat(note.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Texto en blanco equivale a campo ausente / Scenario: Firma de recepción como cadena en blanco
    @Test
    void firmaDeRecepcionComoCadenaEnBlanco() {
        DeliveryNoteExtraction note = normalize(set(raw(), "receiptSignaturePresent", "", 1, "Firma:"));

        assertThat(note.receiptSignaturePresent()).isEqualTo(ExtractedField.absent());
        assertThat(note.formatIssues()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Normalización de identificadores fiscales / Scenario: NIF formado solo por separadores
    @Test
    void nifFormadoSoloPorSeparadores() {
        DeliveryNoteExtraction note = normalize(set(raw(), "customer.taxId", " - ", 1, "CIF: -"));

        assertThat(note.customer().taxId()).isEqualTo(ExtractedField.absent());
        assertThat(note.formatIssues()).containsExactly(new FormatIssue("customer.taxId", " - ", 1, "CIF: -"));
    }
}
