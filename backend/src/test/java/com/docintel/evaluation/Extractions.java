package com.docintel.evaluation;

import com.docintel.extraction.ExtractionResult;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Variantes de extracciones para los tests, editando su forma JSON (la de las etiquetas). */
final class Extractions {

    private Extractions() {}

    static ExtractionResult modify(ExtractionResult base, Consumer<ObjectNode> change) {
        ObjectNode json = ExtractionJson.write(base);
        change.accept(json);
        return ExtractionJson.read(base.type(), json);
    }

    /** Pone un campo por ruta ({@code series}, {@code issuer.name}, {@code lines[3].quantity}); {@code null} lo deja ausente. */
    static void set(ObjectNode root, String path, String value) {
        ObjectNode field = (ObjectNode) node(root, path);
        if (value == null) {
            field.putNull("value");
            field.putNull("page");
            field.putNull("quote");
        } else {
            field.put("value", value);
            field.put("page", 1);
            field.put("quote", value);
        }
    }

    static JsonNode node(JsonNode root, String path) {
        JsonNode current = root;
        for (String segment : path.split("\\.")) {
            int bracket = segment.indexOf('[');
            if (bracket < 0) {
                current = current.get(segment);
            } else {
                current = current.get(segment.substring(0, bracket))
                        .get(Integer.parseInt(segment.substring(bracket + 1, segment.length() - 1)));
            }
        }
        return current;
    }

    static ArrayNode array(ObjectNode root, String name) {
        return (ArrayNode) root.get(name);
    }
}
