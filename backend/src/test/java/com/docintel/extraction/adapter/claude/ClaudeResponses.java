package com.docintel.extraction.adapter.claude;

import com.docintel.extraction.RawFixtures;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi.FakeResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Respuestas sintéticas con el formato de la Messages API, construidas a partir de las fixtures brutas. No son
 * grabaciones reales: ningún test llama al LLM.
 */
public final class ClaudeResponses {

    public static final String MODEL = "claude-opus-5-5";
    public static final long INPUT_TOKENS = 1200;
    public static final long OUTPUT_TOKENS = 350;

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private ClaudeResponses() {}

    /** Constructor de un mensaje de respuesta; por defecto, {@code end_turn}, sin contenido y 1 200/350 tokens. */
    public static final class MessageBuilder {
        private String model = MODEL;
        private String stopReason = "end_turn";
        private JsonNode stopDetails;
        private final ArrayNode content = NODES.arrayNode();
        private long inputTokens = INPUT_TOKENS;
        private long outputTokens = OUTPUT_TOKENS;

        public MessageBuilder model(String value) {
            model = value;
            return this;
        }

        /** Motivo de parada; {@code null} lo envía como {@code null}. */
        public MessageBuilder stopReason(String value) {
            stopReason = value;
            return this;
        }

        public MessageBuilder refusalCategory(String category) {
            ObjectNode details = NODES.objectNode();
            details.put("type", "refusal");
            details.put("category", category);
            details.putNull("explanation");
            stopDetails = details;
            return this;
        }

        public MessageBuilder text(String text) {
            ObjectNode block = NODES.objectNode();
            block.put("type", "text");
            block.put("text", text);
            content.add(block);
            return this;
        }

        public MessageBuilder text(JsonNode json) {
            return text(MAPPER.writeValueAsString(json));
        }

        public MessageBuilder thinking(String thinking) {
            ObjectNode block = NODES.objectNode();
            block.put("type", "thinking");
            block.put("thinking", thinking);
            block.put("signature", "firma-sintetica");
            content.add(block);
            return this;
        }

        public MessageBuilder redactedThinking(String data) {
            ObjectNode block = NODES.objectNode();
            block.put("type", "redacted_thinking");
            block.put("data", data);
            content.add(block);
            return this;
        }

        public MessageBuilder usage(long input, long output) {
            inputTokens = input;
            outputTokens = output;
            return this;
        }

        public ObjectNode json() {
            ObjectNode message = NODES.objectNode();
            message.put("id", "msg_test_0001");
            message.put("type", "message");
            message.put("role", "assistant");
            message.put("model", model);
            message.set("content", content.deepCopy());
            if (stopReason == null) {
                message.putNull("stop_reason");
            } else {
                message.put("stop_reason", stopReason);
            }
            message.putNull("stop_sequence");
            if (stopDetails != null) {
                message.set("stop_details", stopDetails);
            }
            ObjectNode usage = message.putObject("usage");
            usage.put("input_tokens", inputTokens);
            usage.put("output_tokens", outputTokens);
            return message;
        }

        public FakeResponse response() {
            return FakeResponse.json(200, MAPPER.writeValueAsString(json()));
        }
    }

    public static MessageBuilder message() {
        return new MessageBuilder();
    }

    /** «La respuesta correcta de factura» con la salida bruta dada (por defecto, la fixture de la factura). */
    public static MessageBuilder invoice(JsonNode raw) {
        return message().text(raw);
    }

    public static MessageBuilder invoice() {
        return invoice(RawFixtures.load(RawFixtures.INVOICE_F_2026_001));
    }

    public static MessageBuilder deliveryNote(JsonNode raw) {
        return message().text(raw);
    }

    public static MessageBuilder deliveryNote() {
        return deliveryNote(RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457));
    }

    /** Modelo de «la respuesta correcta de clasificación». */
    static final String CLASSIFICATION_MODEL = "claude-haiku-5-5";
    /** Texto de «la respuesta correcta de clasificación». */
    static final String CLASSIFICATION_TEXT =
            "{\"candidates\":[\"INVOICE\"],\"reason\":\"Contiene 'FACTURA Nº F-2026/001'\"}";

    /** «La respuesta correcta de clasificación»: Haiku 5.5, {@code end_turn}, 1 000/50 tokens y el texto dado. */
    public static MessageBuilder classification(String text) {
        return message().model(CLASSIFICATION_MODEL).usage(1000, 50).text(text);
    }

    /** «La respuesta correcta de clasificación» con candidatos {@code [INVOICE]}. */
    public static MessageBuilder classification() {
        return classification(CLASSIFICATION_TEXT);
    }

    /** Respuesta de ejemplo con un bloque {@code thinking} y la fixture de la factura ({@code claude/message-with-thinking.json}). */
    public static FakeResponse messageWithThinking() {
        return FakeResponse.json(200, resource("claude/message-with-thinking.json"));
    }

    /**
     * Respuesta de error de la API con {@code error.type} y {@code error.message}, y las cabeceras
     * {@code retry-after-ms: 0} y {@code retry-after: 0} para que los reintentos del SDK no esperen.
     */
    public static FakeResponse error(int status, String type, String message) {
        ObjectNode body = NODES.objectNode();
        body.put("type", "error");
        ObjectNode error = body.putObject("error");
        error.put("type", type);
        error.put("message", message);
        return new FakeResponse(status, Map.of(
                "Content-Type", "application/json",
                "retry-after-ms", "0",
                "retry-after", "0",
                "request-id", "req_test_0001"), MAPPER.writeValueAsString(body), null);
    }

    public static FakeResponse html(int status, String body) {
        return new FakeResponse(status, Map.of("Content-Type", "text/html"), body, null);
    }

    /** Textos de los bloques {@code text} de un mensaje, en orden. */
    public static List<String> texts(JsonNode message) {
        return message.get("content").valueStream()
                .filter(block -> block.get("type").stringValue().equals("text"))
                .map(block -> block.get("text").stringValue())
                .toList();
    }

    public static String resource(String name) {
        try (InputStream in = ClaudeResponses.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalArgumentException("no existe el recurso " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
