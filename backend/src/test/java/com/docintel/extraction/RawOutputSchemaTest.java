package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.path.NodePath;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class RawOutputSchemaTest {

    private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    static Schema schema(String name) {
        InputStream in = RawOutputSchemaTest.class.getClassLoader().getResourceAsStream("schemas/" + name);
        assertThat(in).as("esquema " + name).isNotNull();
        return REGISTRY.getSchema(in);
    }

    /** Ruta de la instancia con el formato de las rutas de campo ({@code lines[0].amount}). */
    static String path(Error error) {
        NodePath location = error.getInstanceLocation();
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < location.getNameCount(); i++) {
            Object element = location.getElement(i);
            if (element instanceof Integer index) {
                path.append('[').append(index).append(']');
            } else {
                path.append(path.isEmpty() ? "" : ".").append(element);
            }
        }
        return path.toString();
    }

    // Spec: extraction-schema / Requirement: Esquemas JSON de la salida bruta / Scenario: Salida bruta de factura válida
    @Test
    void salidaBrutaDeFacturaValida() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        assertThat(raw.get("total")).isEqualTo(RawFixtures.field("181,50", 1, "TOTAL 181,50"));

        assertThat(schema("invoice.schema.json").validate(raw)).isEmpty();
    }

    @Test
    void salidaBrutaDeAlbaranValida() {
        assertThat(schema("delivery-note.schema.json").validate(RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457)))
                .isEmpty();
    }

    // Spec: extraction-schema / Requirement: Esquemas JSON de la salida bruta / Scenario: Campo sin la clave quote
    @Test
    void campoSinLaClaveQuote() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        ((ObjectNode) raw.get("total")).remove("quote");

        List<Error> errors = schema("invoice.schema.json").validate(raw);

        assertThat(errors).singleElement().satisfies(error -> {
            assertThat(path(error)).isEqualTo("total");
            assertThat(error.getKeyword()).isEqualTo("required");
            assertThat(error.getProperty()).isEqualTo("quote");
        });
    }

    // Spec: extraction-schema / Requirement: Esquemas JSON de la salida bruta / Scenario: Propiedad no prevista
    @Test
    void propiedadNoPrevista() {
        ObjectNode raw = RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457);
        raw.set("iban", RawFixtures.field("ES9121000418450200051332", 1, "IBAN ES91 2100 0418 4502 0005 1332"));

        List<Error> errors = schema("delivery-note.schema.json").validate(raw);

        assertThat(errors).singleElement().satisfies(error -> {
            assertThat(error.getKeyword()).isEqualTo("additionalProperties");
            assertThat(error.getProperty()).isEqualTo("iban");
        });
    }

    // Spec: extraction-schema / Requirement: Esquemas JSON de la salida bruta / Scenario: Página cero
    @Test
    void paginaCero() {
        ObjectNode raw = RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457);
        RawFixtures.set(raw, "number", "ALB-0457", 0, "ALB-0457");

        List<Error> errors = schema("delivery-note.schema.json").validate(raw);

        assertThat(errors).singleElement().satisfies(error -> {
            assertThat(path(error)).isEqualTo("number.page");
            assertThat(error.getKeyword()).isEqualTo("minimum");
        });
    }

    // Spec: extraction-schema / Requirement: Esquemas JSON de la salida bruta / Scenario: Firma con valor false
    @Test
    void firmaConValorFalse() {
        ObjectNode raw = RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457);
        RawFixtures.set(raw, "receiptSignaturePresent", false, 1, "Firma:");

        List<Error> errors = schema("delivery-note.schema.json").validate(raw);

        assertThat(errors).singleElement().satisfies(error -> {
            assertThat(path(error)).isEqualTo("receiptSignaturePresent.value");
            assertThat(error.getKeyword()).isEqualTo("enum");
        });
    }

    @Test
    void losValoresDeTextoNoAdmitenNumeros() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        ((ObjectNode) raw.get("total")).put("value", 181.5);

        assertThat(schema("invoice.schema.json").validate(raw))
                .singleElement()
                .satisfies(error -> assertThat(path(error)).isEqualTo("total.value"));
    }
}
