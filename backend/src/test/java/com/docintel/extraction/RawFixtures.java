package com.docintel.extraction;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Utilidades de test para las salidas brutas grabadas en {@code src/test/resources/fixtures/raw/}. Ningún test
 * llama a un LLM real: estas fixtures sustituyen a su respuesta.
 */
public final class RawFixtures {

    public static final String INVOICE_F_2026_001 = "invoice-f-2026-001";
    public static final String DELIVERY_NOTE_ALB_0457 = "delivery-note-alb-0457";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Pattern SEGMENT = Pattern.compile("([A-Za-z]+)(?:\\[(\\d+)])?");

    private RawFixtures() {}

    /** Carga una fixture bruta como árbol JSON modificable (copia nueva en cada llamada). */
    public static ObjectNode load(String name) {
        return (ObjectNode) MAPPER.readTree(resource("fixtures/raw/" + name + ".json"));
    }

    /** Texto de la página 1 grabado junto a la fixture. */
    public static Map<Integer, String> pages(String name) {
        try (InputStream in = RawFixtures.class.getClassLoader()
                .getResourceAsStream("fixtures/raw/" + name + ".page1.txt")) {
            return Map.of(1, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonNode parse(String json) {
        return MAPPER.readTree(json);
    }

    public static ObjectNode field(Object value, Integer page, String quote) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        switch (value) {
            case null -> node.putNull("value");
            case Boolean b -> node.put("value", b);
            default -> node.put("value", value.toString());
        }
        if (page == null) {
            node.putNull("page");
        } else {
            node.put("page", page);
        }
        if (quote == null) {
            node.putNull("quote");
        } else {
            node.put("quote", quote);
        }
        return node;
    }

    public static ObjectNode absentField() {
        return field(null, null, null);
    }

    /** Sustituye el campo hoja de la ruta (por ejemplo {@code lines[1].amount}) por {@code { value, page, quote }}. */
    public static ObjectNode set(ObjectNode root, String path, Object value, Integer page, String quote) {
        int dot = path.lastIndexOf('.');
        ObjectNode parent = dot < 0 ? root : (ObjectNode) navigate(root, path.substring(0, dot));
        parent.set(path.substring(dot + 1), field(value, page, quote));
        return root;
    }

    /** Sustituye el valor del campo conservando una cita igual al propio valor en la página 1. */
    public static ObjectNode setValue(ObjectNode root, String path, String value) {
        return set(root, path, value, 1, value);
    }

    public static ObjectNode setAbsent(ObjectNode root, String path) {
        return set(root, path, null, null, null);
    }

    /** Devuelve el array de la ruta (por ejemplo {@code lines}). */
    public static ArrayNode array(ObjectNode root, String path) {
        return (ArrayNode) navigate(root, path);
    }

    /** Crea un objeto con un campo {@code { value, page: 1, quote: value }} por cada par nombre-valor (valor nulo: ausente). */
    public static ObjectNode object(String... namesAndValues) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            String value = namesAndValues[i + 1];
            node.set(namesAndValues[i], value == null ? absentField() : field(value, 1, value));
        }
        return node;
    }

    /**
     * Texto por página construido con todas las citas de la salida bruta, para que cada cita tenga respaldo. Siempre
     * incluye la página 1.
     */
    public static Map<Integer, String> pagesFromQuotes(JsonNode root) {
        Map<Integer, List<String>> quotes = new TreeMap<>();
        quotes.put(1, new ArrayList<>());
        collectQuotes(root, quotes);
        Map<Integer, String> pages = new LinkedHashMap<>();
        quotes.forEach((page, list) -> pages.put(page, String.join("\n", list)));
        return pages;
    }

    private static void collectQuotes(JsonNode node, Map<Integer, List<String>> quotes) {
        if (node.isObject() && node.has("quote") && node.has("page")) {
            JsonNode page = node.get("page");
            JsonNode quote = node.get("quote");
            if (page.isIntegralNumber() && page.intValue() >= 1 && quote.isString()) {
                quotes.computeIfAbsent(page.intValue(), p -> new ArrayList<>()).add(quote.stringValue());
            }
            return;
        }
        if (node.isObject()) {
            for (String name : node.propertyNames()) {
                collectQuotes(node.get(name), quotes);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collectQuotes(node.get(i), quotes);
            }
        }
    }

    private static JsonNode navigate(JsonNode root, String path) {
        JsonNode current = root;
        for (String segment : path.split("\\.")) {
            Matcher matcher = SEGMENT.matcher(segment);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("ruta no válida: " + path);
            }
            current = current.get(matcher.group(1));
            if (matcher.group(2) != null) {
                current = current.get(Integer.parseInt(matcher.group(2)));
            }
        }
        return current;
    }

    private static InputStream resource(String name) {
        InputStream in = RawFixtures.class.getClassLoader().getResourceAsStream(name);
        if (in == null) {
            throw new IllegalArgumentException("no existe el recurso " + name);
        }
        return in;
    }
}
