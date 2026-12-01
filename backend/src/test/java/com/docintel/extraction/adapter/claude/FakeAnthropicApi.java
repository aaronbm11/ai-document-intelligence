package com.docintel.extraction.adapter.claude;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Servidor HTTP falso de la Messages API para tests, sobre el {@code HttpServer} del JDK en un puerto libre de
 * {@code 127.0.0.1}. Responde con las respuestas encoladas, en orden, y registra cada petición. Nunca llama a la API
 * real. Se cierra con {@link #close()} (en {@code @AfterEach}).
 */
public final class FakeAnthropicApi implements AutoCloseable {

    /** Respuesta encolada: código, cabeceras, cuerpo y retardo antes de responder. */
    public record FakeResponse(int status, Map<String, String> headers, String body, Duration delay) {

        public FakeResponse {
            headers = Map.copyOf(headers);
            delay = delay == null ? Duration.ZERO : delay;
        }

        public static FakeResponse json(int status, String body) {
            return new FakeResponse(status, Map.of("Content-Type", "application/json"), body, Duration.ZERO);
        }

        public FakeResponse withDelay(Duration value) {
            return new FakeResponse(status, headers, body, value);
        }
    }

    /** Petición recibida: método, ruta, cabeceras (nombres en minúsculas) y cuerpo. */
    public record RecordedRequest(String method, String path, Map<String, String> headers, String body) {

        /** Cuerpo parseado con Jackson 3. */
        public JsonNode json() {
            return MAPPER.readTree(body);
        }

        public String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }
    }

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final ConcurrentLinkedQueue<FakeResponse> responses = new ConcurrentLinkedQueue<>();
    private final List<RecordedRequest> requests = Collections.synchronizedList(new ArrayList<>());

    public FakeAnthropicApi() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("no se pudo arrancar el servidor falso", e);
        }
        server.createContext("/", this::handle);
        server.setExecutor(executor);
        server.start();
    }

    /** URL base del servidor ({@code http://127.0.0.1:<puerto>}). */
    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public FakeAnthropicApi enqueue(FakeResponse... values) {
        responses.addAll(List.of(values));
        return this;
    }

    public List<RecordedRequest> requests() {
        synchronized (requests) {
            return List.copyOf(requests);
        }
    }

    public int requestCount() {
        return requests.size();
    }

    /** Única petición recibida (falla si no hay exactamente una). */
    public RecordedRequest onlyRequest() {
        List<RecordedRequest> received = requests();
        if (received.size() != 1) {
            throw new AssertionError("se esperaba 1 petición y hay " + received.size());
        }
        return received.getFirst();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Map<String, String> headers = new LinkedHashMap<>();
            exchange.getRequestHeaders().forEach((name, values) ->
                    headers.put(name.toLowerCase(Locale.ROOT), String.join(",", values)));
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new RecordedRequest(
                    exchange.getRequestMethod(), exchange.getRequestURI().getPath(), headers, body));

            FakeResponse response = responses.poll();
            if (response == null) {
                response = FakeResponse.json(418, "{\"type\":\"error\",\"error\":{\"type\":\"test_error\","
                        + "\"message\":\"el servidor falso no tiene más respuestas encoladas\"}}");
            }
            if (!response.delay().isZero()) {
                try {
                    Thread.sleep(response.delay());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
            response.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
            exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            }
        } catch (IOException e) {
            // El cliente cerró la conexión (por ejemplo, por tiempo agotado): no hay a quién responder.
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
