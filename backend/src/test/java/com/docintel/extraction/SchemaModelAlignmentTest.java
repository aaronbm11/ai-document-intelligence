package com.docintel.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SchemaModelAlignmentTest {

    /** Quedan fuera de la comparación: metadatos e incidencias de formato (y «es valorado», que no es componente). */
    private static final Set<String> EXCLUDED = Set.of("metadata", "formatIssues");

    // Spec: extraction-schema / Requirement: Esquemas JSON de la salida bruta / Scenario: Esquema y modelo alineados
    @Test
    void esquemaYModeloDeFacturaAlineados() {
        assertThat(modelPaths(InvoiceExtraction.class)).isEqualTo(schemaPaths("invoice.schema.json"));
    }

    // Spec: extraction-schema / Requirement: Esquemas JSON de la salida bruta / Scenario: Esquema y modelo alineados
    @Test
    void esquemaYModeloDeAlbaranAlineados() {
        Set<String> model = modelPaths(DeliveryNoteExtraction.class);

        assertThat(model).isEqualTo(schemaPaths("delivery-note.schema.json"));
        assertThat(model).doesNotContain("valued", "isValued", "metadata", "formatIssues");
    }

    @Test
    void lasRutasIncluyenListasYPartes() {
        assertThat(modelPaths(InvoiceExtraction.class))
                .contains("lines[].amount", "taxBreakdown[].rate", "withholding.amount", "issuer.taxId", "number");
    }

    static Set<String> modelPaths(Class<?> recordType) {
        Set<String> paths = new TreeSet<>();
        collectModel(recordType, "", paths);
        return paths;
    }

    private static void collectModel(Class<?> recordType, String prefix, Set<String> paths) {
        for (RecordComponent component : recordType.getRecordComponents()) {
            if (prefix.isEmpty() && EXCLUDED.contains(component.getName())) {
                continue;
            }
            collectType(component.getGenericType(), prefix + component.getName(), paths);
        }
    }

    private static void collectType(Type type, String path, Set<String> paths) {
        Class<?> raw = type instanceof ParameterizedType p ? (Class<?>) p.getRawType() : (Class<?>) type;
        if (raw == ExtractedField.class) {
            paths.add(path);
        } else if (raw == List.class) {
            Type element = ((ParameterizedType) type).getActualTypeArguments()[0];
            collectType(element, path + "[]", paths);
        } else if (raw.isRecord()) {
            collectModel(raw, path + ".", paths);
        } else {
            throw new AssertionError("tipo no previsto en el resultado normalizado: " + type + " en " + path);
        }
    }

    static Set<String> schemaPaths(String schemaName) {
        JsonNode schema;
        try (InputStream in = SchemaModelAlignmentTest.class.getClassLoader()
                .getResourceAsStream("schemas/" + schemaName)) {
            schema = JsonMapper.builder().build().readTree(in);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        Set<String> paths = new TreeSet<>();
        collectSchema(schema, schema, "", paths);
        return paths;
    }

    private static void collectSchema(JsonNode root, JsonNode node, String path, Set<String> paths) {
        if (node.has("$ref")) {
            String ref = node.get("$ref").stringValue();
            if (ref.equals("#/$defs/field") || ref.equals("#/$defs/affirmativeField")) {
                paths.add(path);
                return;
            }
            String def = ref.substring("#/$defs/".length());
            collectSchema(root, root.get("$defs").get(def), path, paths);
        } else if (node.has("items")) {
            collectSchema(root, node.get("items"), path + "[]", paths);
        } else if (node.has("properties")) {
            JsonNode properties = node.get("properties");
            for (String name : properties.propertyNames()) {
                collectSchema(root, properties.get(name), path.isEmpty() ? name : path + "." + name, paths);
            }
        } else {
            throw new AssertionError("nodo de esquema no previsto en " + path + ": " + node);
        }
    }
}
