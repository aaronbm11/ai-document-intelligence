package com.docintel.extraction.adapter.claude;

import com.docintel.extraction.DocumentType;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Esquema de salida que se envía a la API, derivado en memoria de {@code schemas/<tipo>.schema.json} (extracción) o de
 * {@code schemas/classification.schema.json} (clasificación): copia del esquema local sin las claves {@code $schema},
 * {@code title} y {@code minimum} en ningún nivel. Los esquemas locales siguen siendo la única fuente de verdad.
 */
final class ClaudeOutputSchema {

    /** Claves que structured outputs no admite ({@code minimum}) o que solo son metadatos. */
    static final Set<String> REMOVED_KEYWORDS = Set.of("$schema", "title", "minimum");

    /** Palabras clave cuyo valor es un mapa de nombres (de propiedad o de definición) a esquemas. */
    private static final Set<String> NAME_MAPS = Set.of("properties", "$defs");

    private static final Map<DocumentType, String> RESOURCES = Map.of(
            DocumentType.INVOICE, "schemas/invoice.schema.json",
            DocumentType.DELIVERY_NOTE, "schemas/delivery-note.schema.json");

    /** Esquema local de la clasificación. */
    static final String CLASSIFICATION_RESOURCE = "schemas/classification.schema.json";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ClaudeOutputSchema() {}

    /**
     * Esquema derivado del tipo (copia nueva en cada llamada).
     *
     * @throws IllegalArgumentException si el tipo es nulo o {@code UNSUPPORTED}
     */
    static ObjectNode derive(DocumentType type) {
        String resource = type == null ? null : RESOURCES.get(type);
        if (resource == null) {
            throw new IllegalArgumentException("solo hay esquema para INVOICE y DELIVERY_NOTE: " + type);
        }
        return deriveFrom(resource);
    }

    /** Esquema de clasificación derivado (copia nueva en cada llamada). */
    static ObjectNode deriveClassification() {
        return deriveFrom(CLASSIFICATION_RESOURCE);
    }

    private static ObjectNode deriveFrom(String resource) {
        return (ObjectNode) strip(loadLocal(resource));
    }

    /** Esquema local tal cual está en el classpath. */
    static JsonNode loadLocal(String resource) {
        try (InputStream in = ClaudeOutputSchema.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("no existe el esquema " + resource);
            }
            return MAPPER.readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo leer el esquema " + resource, e);
        }
    }

    /** Copia de un nodo de esquema sin las palabras clave eliminadas. */
    private static JsonNode strip(JsonNode node) {
        if (node.isObject()) {
            ObjectNode copy = JsonNodeFactory.instance.objectNode();
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                String keyword = entry.getKey();
                if (REMOVED_KEYWORDS.contains(keyword)) {
                    continue;
                }
                if (NAME_MAPS.contains(keyword) && entry.getValue().isObject()) {
                    // Dentro de properties y $defs las claves son nombres, no palabras clave: se conservan.
                    ObjectNode names = JsonNodeFactory.instance.objectNode();
                    for (Map.Entry<String, JsonNode> named : entry.getValue().properties()) {
                        names.set(named.getKey(), strip(named.getValue()));
                    }
                    copy.set(keyword, names);
                } else {
                    copy.set(keyword, strip(entry.getValue()));
                }
            }
            return copy;
        }
        if (node.isArray()) {
            ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            node.forEach(element -> copy.add(strip(element)));
            return copy;
        }
        return node.deepCopy();
    }
}
