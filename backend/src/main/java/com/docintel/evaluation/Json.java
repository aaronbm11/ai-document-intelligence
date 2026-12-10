package com.docintel.evaluation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * JSON de la evaluación con Jackson 3: decimales exactos (sin notación científica ni ceros quitados), claves repetidas
 * rechazadas y una salida con sangría de dos espacios y saltos {@code \n}, igual en cualquier sistema.
 */
final class Json {

    static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    private static final ObjectWriter PRETTY = MAPPER.writer().with(new DefaultPrettyPrinter()
            .withObjectIndenter(new DefaultIndenter("  ", "\n"))
            .withArrayIndenter(new DefaultIndenter("  ", "\n")));

    private Json() {}

    /**
     * Lee un texto JSON.
     *
     * @throws IllegalArgumentException si no es JSON válido (el mensaje no lleva el texto)
     */
    static JsonNode parse(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("JSON no válido: " + e.getOriginalMessage());
        }
    }

    /** JSON con sangría y un salto de línea final. */
    static String pretty(JsonNode node) {
        return PRETTY.writeValueAsString(node) + "\n";
    }

    /** JSON en una sola línea. */
    static String compact(JsonNode node) {
        return MAPPER.writeValueAsString(node);
    }

    static ObjectNode object() {
        return JsonNodeFactory.instance.objectNode();
    }

    static ArrayNode array() {
        return JsonNodeFactory.instance.arrayNode();
    }

    /**
     * Comprueba que el nodo es un objeto sin más claves que las admitidas.
     *
     * @throws IllegalArgumentException si no es un objeto o tiene una clave desconocida
     */
    static void requireObject(JsonNode node, String where, Set<String> allowed) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException(where + " debe ser un objeto JSON");
        }
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            if (!allowed.contains(entry.getKey())) {
                throw new IllegalArgumentException("clave desconocida en " + where + ": " + entry.getKey());
            }
        }
    }

    /** Comprueba que el objeto tiene todas las claves obligatorias. */
    static void requireKeys(JsonNode node, String where, List<String> required) {
        for (String key : required) {
            if (!node.has(key)) {
                throw new IllegalArgumentException("falta la clave " + key + " en " + where);
            }
        }
    }

    static String text(JsonNode node, String key, String where) {
        JsonNode value = node.get(key);
        if (value == null || !value.isString()) {
            throw new IllegalArgumentException(where + "." + key + " debe ser un texto");
        }
        return value.stringValue();
    }

    /** Texto o {@code null} si la clave falta o es {@code null}. */
    static String optionalText(JsonNode node, String key, String where) {
        JsonNode value = node.get(key);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw new IllegalArgumentException(where + "." + key + " debe ser un texto o null");
        }
        return value.stringValue();
    }

    static boolean bool(JsonNode node, String key, String where) {
        JsonNode value = node.get(key);
        if (value == null || !value.isBoolean()) {
            throw new IllegalArgumentException(where + "." + key + " debe ser true o false");
        }
        return value.booleanValue();
    }

    static long integer(JsonNode node, String key, String where) {
        JsonNode value = node.get(key);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IllegalArgumentException(where + "." + key + " debe ser un entero");
        }
        return value.longValue();
    }

    static java.math.BigDecimal decimal(JsonNode node, String key, String where) {
        JsonNode value = node.get(key);
        if (value == null || !value.isNumber()) {
            throw new IllegalArgumentException(where + "." + key + " debe ser un número");
        }
        return value.decimalValue();
    }

    static java.math.BigDecimal optionalDecimal(JsonNode node, String key, String where) {
        JsonNode value = node.get(key);
        if (value == null || value.isNull()) {
            return null;
        }
        return decimal(node, key, where);
    }

    static List<JsonNode> list(JsonNode node, String key, String where) {
        JsonNode value = node.get(key);
        if (value == null || !value.isArray()) {
            throw new IllegalArgumentException(where + "." + key + " debe ser una lista");
        }
        List<JsonNode> items = new ArrayList<>();
        value.forEach(items::add);
        return items;
    }
}
