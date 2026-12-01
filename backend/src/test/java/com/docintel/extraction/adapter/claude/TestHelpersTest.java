package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.RawFixtures;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Tests propios de los helpers {@link FakeAnthropicApi} y {@link ClaudeResponses} (sin el SDK). */
class TestHelpersTest {

    private final FakeAnthropicApi api = new FakeAnthropicApi();
    private final HttpClient http = HttpClient.newHttpClient();

    @AfterEach
    void close() {
        api.close();
        http.close();
    }

    private HttpResponse<String> post(String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(api.baseUrl() + "/v1/messages"))
                        .header("x-api-key", "clave-de-prueba")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real
    @Test
    void elServidorFalsoRespondeEnOrdenYRegistraLasPeticiones() throws Exception {
        api.enqueue(ClaudeResponses.error(429, "rate_limit_error", "despacio"), ClaudeResponses.invoice().response());

        HttpResponse<String> first = post("{\"a\":1}");
        HttpResponse<String> second = post("{\"b\":2}");
        HttpResponse<String> third = post("{}");

        assertThat(api.baseUrl()).startsWith("http://127.0.0.1:");
        assertThat(first.statusCode()).isEqualTo(429);
        assertThat(first.headers().firstValue("retry-after-ms")).hasValue("0");
        assertThat(first.headers().firstValue("retry-after")).hasValue("0");
        assertThat(RawFixtures.parse(first.body()).at("/error/type").stringValue()).isEqualTo("rate_limit_error");
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(third.statusCode()).isEqualTo(418);
        assertThat(api.requests()).hasSize(3);
        FakeAnthropicApi.RecordedRequest request = api.requests().getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/v1/messages");
        assertThat(request.header("X-Api-Key")).isEqualTo("clave-de-prueba");
        assertThat(request.json().get("a").intValue()).isEqualTo(1);
    }

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real
    @Test
    void elServidorFalsoAplicaElRetardo() throws Exception {
        api.enqueue(ClaudeResponses.invoice().response().withDelay(Duration.ofMillis(300)));

        long start = System.nanoTime();
        HttpResponse<String> response = post("{}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(300));
    }

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real
    @Test
    void lasRespuestasSinteticasTienenElFormatoDeLaMessagesApi() {
        JsonNode message = ClaudeResponses.invoice().json();

        assertThat(message.get("type").stringValue()).isEqualTo("message");
        assertThat(message.get("role").stringValue()).isEqualTo("assistant");
        assertThat(message.get("model").stringValue()).isEqualTo("claude-opus-5-5");
        assertThat(message.get("stop_reason").stringValue()).isEqualTo("end_turn");
        assertThat(message.at("/usage/input_tokens").longValue()).isEqualTo(1200);
        assertThat(message.at("/usage/output_tokens").longValue()).isEqualTo(350);
        assertThat(ClaudeResponses.texts(message)).singleElement()
                .satisfies(text -> assertThat(RawFixtures.parse(text))
                        .isEqualTo(RawFixtures.load(RawFixtures.INVOICE_F_2026_001)));

        JsonNode refusal = ClaudeResponses.message().stopReason("refusal").refusalCategory("cyber").json();
        assertThat(refusal.at("/stop_details/category").stringValue()).isEqualTo("cyber");
        assertThat(refusal.get("content").isEmpty()).isTrue();
    }

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real
    @Test
    void laRespuestaDeEjemploConPensamientoLlevaLaFactura() {
        JsonNode message = RawFixtures.parse(ClaudeResponses.messageWithThinking().body());

        assertThat(message.at("/content/0/type").stringValue()).isEqualTo("thinking");
        assertThat(message.at("/content/0/thinking").stringValue()).isEqualTo("Analizo la factura");
        assertThat(ClaudeResponses.texts(message)).singleElement()
                .satisfies(text -> assertThat(RawFixtures.parse(text))
                        .isEqualTo(RawFixtures.load(RawFixtures.INVOICE_F_2026_001)));
    }
}
