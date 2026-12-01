package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentType;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Esquema de clasificación derivado de {@code schemas/classification.schema.json}. */
class ClaudeClassificationSchemaTest {

    private static final Set<String> ALLOWED =
            Set.of("type", "properties", "required", "additionalProperties", "items", "enum");

    // Spec: claude-classification / Requirement: Esquema de clasificación / Scenario: Palabras clave admitidas
    @Test
    void palabrasClaveAdmitidas() {
        ObjectNode schema = ClaudeOutputSchema.deriveClassification();
        Set<String> keywords = new TreeSet<>();
        collectKeywords(schema, keywords);

        assertThat(keywords).isNotEmpty().allMatch(ALLOWED::contains);
        assertThat(schema.get("additionalProperties").isBoolean()).isTrue();
        assertThat(schema.get("additionalProperties").booleanValue()).isFalse();
        assertThat(schema.get("required").valueStream().map(JsonNode::stringValue).toList())
                .containsExactly("candidates", "reason");
    }

    // Spec: claude-classification / Requirement: Esquema de clasificación / Scenario: Tipos alineados con el catálogo
    @Test
    void tiposAlineadosConElCatalogo() {
        List<String> enumValues = ClaudeOutputSchema.deriveClassification().at("/properties/candidates/items/enum")
                .valueStream().map(JsonNode::stringValue).toList();

        assertThat(enumValues).containsExactly("INVOICE", "DELIVERY_NOTE", "UNSUPPORTED");
        assertThat(enumValues).isEqualTo(Arrays.stream(DocumentType.values()).map(Enum::name).toList());
    }

    // Spec: claude-classification / Requirement: Esquema de clasificación
    @Test
    void derivadoQuitandoSoloSchemaYTitle() {
        ObjectNode expected = (ObjectNode) ClaudeOutputSchema.loadLocal(ClaudeOutputSchema.CLASSIFICATION_RESOURCE)
                .deepCopy();
        assertThat(expected.has("$schema")).isTrue();
        assertThat(expected.has("title")).isTrue();
        expected.remove("$schema");
        expected.remove("title");

        assertThat(ClaudeOutputSchema.deriveClassification()).isEqualTo(expected);
    }

    private static void collectKeywords(JsonNode node, Set<String> keywords) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                keywords.add(entry.getKey());
                if (entry.getKey().equals("properties")) {
                    entry.getValue().forEach(child -> collectKeywords(child, keywords));
                } else {
                    collectKeywords(entry.getValue(), keywords);
                }
            }
        } else if (node.isArray()) {
            node.forEach(child -> collectKeywords(child, keywords));
        }
    }
}
