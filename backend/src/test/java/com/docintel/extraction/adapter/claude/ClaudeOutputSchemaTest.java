package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.DocumentType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ClaudeOutputSchemaTest {

    private static final Set<String> ALLOWED = Set.of(
            "type", "properties", "required", "additionalProperties", "items", "enum", "$ref", "$defs");
    private static final Map<DocumentType, String> LOCAL = Map.of(
            DocumentType.INVOICE, "schemas/invoice.schema.json",
            DocumentType.DELIVERY_NOTE, "schemas/delivery-note.schema.json");

    // Spec: claude-extraction / Requirement: Esquema de salida para la API / Scenario: Solo palabras clave admitidas
    @ParameterizedTest
    @EnumSource(value = DocumentType.class, names = {"INVOICE", "DELIVERY_NOTE"})
    void soloPalabrasClaveAdmitidas(DocumentType type) {
        Set<String> keywords = new TreeSet<>();
        collectKeywords(ClaudeOutputSchema.derive(type), keywords);

        assertThat(keywords).isNotEmpty().allMatch(ALLOWED::contains);
    }

    // Spec: claude-extraction / Requirement: Esquema de salida para la API / Scenario: Página sin mínimo
    @Test
    void paginaSinMinimo() {
        JsonNode page = ClaudeOutputSchema.derive(DocumentType.INVOICE).at("/$defs/field/properties/page");

        assertThat(page).isEqualTo(JsonMapper.builder().build().readTree("{\"type\": [\"integer\", \"null\"]}"));
    }

    // Spec: claude-extraction / Requirement: Esquema de salida para la API / Scenario: Objetos cerrados
    @ParameterizedTest
    @EnumSource(value = DocumentType.class, names = {"INVOICE", "DELIVERY_NOTE"})
    void objetosCerrados(DocumentType type) {
        List<JsonNode> objects = new ArrayList<>();
        collectObjectsWithProperties(ClaudeOutputSchema.derive(type), objects);

        assertThat(objects).isNotEmpty().allSatisfy(node -> {
            assertThat(node.get("additionalProperties").isBoolean()).isTrue();
            assertThat(node.get("additionalProperties").booleanValue()).isFalse();
            Set<String> required = new TreeSet<>();
            node.get("required").forEach(name -> required.add(name.stringValue()));
            assertThat(required).isEqualTo(new TreeSet<>(node.get("properties").propertyNames()));
            assertThat(node.get("required").size()).isEqualTo(required.size());
        });
    }

    // Spec: claude-extraction / Requirement: Esquema de salida para la API / Scenario: Firma afirmativa conservada
    @Test
    void firmaAfirmativaConservada() {
        JsonNode value = ClaudeOutputSchema.derive(DocumentType.DELIVERY_NOTE)
                .at("/$defs/affirmativeField/properties/value");

        assertThat(value).isEqualTo(JsonMapper.builder().build().readTree("{\"enum\": [true, null]}"));
    }

    // Spec: claude-extraction / Requirement: Esquema de salida para la API / Scenario: Rutas alineadas con el esquema local
    @ParameterizedTest
    @EnumSource(value = DocumentType.class, names = {"INVOICE", "DELIVERY_NOTE"})
    void rutasAlineadasConElEsquemaLocal(DocumentType type) throws IOException {
        JsonNode local = ClaudeOutputSchema.loadLocal(LOCAL.get(type));
        JsonNode derived = ClaudeOutputSchema.derive(type);

        Set<String> localPaths = leafPaths(local);
        assertThat(localPaths).isNotEmpty();
        assertThat(leafPaths(derived)).isEqualTo(localPaths);
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(LOCAL.get(type))) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(text).contains("\"minimum\": 1");
        }
        assertThat(local.at("/$defs/field/properties/page/minimum").intValue()).isEqualTo(1);
    }

    // Spec: claude-extraction / Requirement: Esquema de salida para la API
    @Test
    void sinCambiosSalvoLasClavesQuitadas() {
        JsonNode local = ClaudeOutputSchema.loadLocal("schemas/invoice.schema.json").deepCopy();
        tools.jackson.databind.node.ObjectNode expected = (tools.jackson.databind.node.ObjectNode) local;
        expected.remove("$schema");
        expected.remove("title");
        ((tools.jackson.databind.node.ObjectNode) expected.at("/$defs/field/properties/page")).remove("minimum");

        assertThat(ClaudeOutputSchema.derive(DocumentType.INVOICE)).isEqualTo(expected);
    }

    // Spec: claude-extraction / Requirement: Esquema de salida para la API
    @Test
    void tipoNoSoportadoRechazado() {
        assertThatThrownBy(() -> ClaudeOutputSchema.derive(DocumentType.UNSUPPORTED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void collectKeywords(JsonNode node, Set<String> keywords) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                keywords.add(entry.getKey());
                if (entry.getKey().equals("properties") || entry.getKey().equals("$defs")) {
                    entry.getValue().forEach(child -> collectKeywords(child, keywords));
                } else {
                    collectKeywords(entry.getValue(), keywords);
                }
            }
        } else if (node.isArray()) {
            node.forEach(child -> collectKeywords(child, keywords));
        }
    }

    private static void collectObjectsWithProperties(JsonNode node, List<JsonNode> objects) {
        if (node.isObject()) {
            if (node.has("properties")) {
                objects.add(node);
            }
            node.forEach(child -> collectObjectsWithProperties(child, objects));
        } else if (node.isArray()) {
            node.forEach(child -> collectObjectsWithProperties(child, objects));
        }
    }

    /** Rutas de los campos hoja {@code { value, page, quote }}, con el criterio de «Esquema y modelo alineados». */
    static Set<String> leafPaths(JsonNode schema) {
        Set<String> paths = new TreeSet<>();
        collectLeaves(schema, schema, "", paths);
        return paths;
    }

    private static void collectLeaves(JsonNode root, JsonNode node, String path, Set<String> paths) {
        if (node.has("$ref")) {
            String def = node.get("$ref").stringValue().substring("#/$defs/".length());
            JsonNode target = root.get("$defs").get(def);
            if (isLeaf(target)) {
                paths.add(path);
            } else {
                collectLeaves(root, target, path, paths);
            }
        } else if (node.has("items")) {
            collectLeaves(root, node.get("items"), path + "[]", paths);
        } else if (node.has("properties")) {
            if (isLeaf(node)) {
                paths.add(path);
                return;
            }
            for (String name : node.get("properties").propertyNames()) {
                collectLeaves(root, node.get("properties").get(name), path.isEmpty() ? name : path + "." + name,
                        paths);
            }
        } else {
            throw new AssertionError("nodo de esquema no previsto en " + path + ": " + node);
        }
    }

    private static boolean isLeaf(JsonNode node) {
        return node.has("properties")
                && new TreeSet<>(node.get("properties").propertyNames()).equals(Set.of("value", "page", "quote"));
    }
}
