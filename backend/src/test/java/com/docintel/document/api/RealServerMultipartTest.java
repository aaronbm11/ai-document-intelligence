package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/**
 * Aplicación arrancada en un puerto aleatorio de {@code 127.0.0.1} (Tomcat real) con un límite de 1 KB: MockMvc no
 * aplica los límites de multipart ni analiza el multipart como Tomcat. Se usa el {@code HttpClient} del JDK contra
 * {@code 127.0.0.1}, no {@code localhost}, que podría resolver a {@code ::1}. Ninguna petición llega al LLM.
 */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"docintel.processing.max-file-size=1KB", "docintel.extraction.claude.api-key="})
class RealServerMultipartTest {

    private static final String BOUNDARY = "limite-de-test-7d1f";

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void closeClient() {
        client.close();
    }

    private URI uri() {
        return URI.create("http://127.0.0.1:" + port + "/api/documents");
    }

    private HttpResponse<String> post(String contentType, byte[] body) throws Exception {
        return post(contentType, body, null);
    }

    private HttpResponse<String> post(String contentType, byte[] body, String acceptLanguage) throws Exception {
        return post(contentType, body, acceptLanguage, null);
    }

    private HttpResponse<String> post(String contentType, byte[] body, String acceptLanguage, String accept)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri())
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        if (accept != null) {
            request.header("Accept", accept);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> postFile(byte[] content) throws Exception {
        return postFile(content, null);
    }

    private HttpResponse<String> postFile(byte[] content, String acceptLanguage) throws Exception {
        return postFile(content, acceptLanguage, null);
    }

    private HttpResponse<String> postFile(byte[] content, String acceptLanguage, String accept) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"factura.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.writeBytes(content);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return post("multipart/form-data; boundary=" + BOUNDARY, body.toByteArray(), acceptLanguage, accept);
    }

    private static JsonNode problem(HttpResponse<String> response) {
        assertThat(MediaType.parseMediaType(response.headers().firstValue("Content-Type").orElseThrow()))
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        return DocumentControllerTest.MAPPER.readTree(response.body());
    }

    // Spec: document-api / Requirement: Fichero demasiado grande / Scenario: Un byte por encima del límite en el servidor real
    @Test
    void unBytePorEncimaDelLimiteEnElServidorReal() throws Exception {
        byte[] content = Arrays.copyOf("%PDF-".getBytes(StandardCharsets.US_ASCII), 1025);

        HttpResponse<String> response = postFile(content);

        assertThat(response.statusCode()).isEqualTo(413);
        JsonNode problem = problem(response);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:file-too-large");
        assertThat(problem.get("code").stringValue()).isEqualTo("TOO_LARGE");
        assertThat(problem.get("detail").stringValue()).isEqualTo("El fichero supera el tamaño máximo permitido.");
        assertThat(problem.get("instance").stringValue()).isEqualTo("/api/documents");
    }

    // Spec: document-api / Requirement: Fichero demasiado grande / Scenario: Exactamente el límite en el servidor real
    @Test
    void exactamenteElLimiteEnElServidorReal() throws Exception {
        byte[] content = Arrays.copyOf("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII), 1024);

        HttpResponse<String> response = postFile(content);

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(problem(response).get("type").stringValue()).isEqualTo("urn:docintel:problem:file-unreadable");
    }

    // Spec: document-api / Requirement: Errores como Problem Details / Scenario: Multipart mal formado en el servidor real
    @Test
    void multipartMalFormadoEnElServidorReal() throws Exception {
        HttpResponse<String> response = post("multipart/form-data; boundary=XYZ",
                "esto no es multipart".getBytes(StandardCharsets.US_ASCII));

        assertThat(response.statusCode()).isEqualTo(400);
        JsonNode problem = problem(response);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:invalid-request");
        assertThat(response.body()).doesNotContain("Exception");
    }

    // Spec: document-api / Requirement: Idioma de la respuesta / Scenario: Idioma en el servidor real
    @Test
    void idiomaEnElServidorReal() throws Exception {
        byte[] body = "esto no es multipart".getBytes(StandardCharsets.US_ASCII);

        HttpResponse<String> english = post("multipart/form-data; boundary=XYZ", body, "en-US");
        HttpResponse<String> malformed = post("multipart/form-data; boundary=XYZ", body, "en;q=abc");

        assertThat(english.statusCode()).isEqualTo(400);
        assertThat(problem(english).get("title").stringValue()).isEqualTo("Invalid request");
        assertThat(english.headers().firstValue("Content-Language")).hasValue("en");
        assertThat(malformed.statusCode()).isEqualTo(400);
        assertThat(problem(malformed).get("title").stringValue()).isEqualTo("Petición no válida");
        assertThat(malformed.headers().firstValue("Content-Language")).hasValue("es");
    }

    // Spec: document-api / Requirement: Problem Details en inglés / Scenario: Un byte por encima del límite en el servidor real en inglés
    @Test
    void unBytePorEncimaDelLimiteEnElServidorRealEnIngles() throws Exception {
        byte[] content = Arrays.copyOf("%PDF-".getBytes(StandardCharsets.US_ASCII), 1025);

        HttpResponse<String> response = postFile(content, "en");

        assertThat(response.statusCode()).isEqualTo(413);
        JsonNode problem = problem(response);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:file-too-large");
        assertThat(problem.get("code").stringValue()).isEqualTo("TOO_LARGE");
        assertThat(problem.get("title").stringValue()).isEqualTo("File too large");
        assertThat(response.headers().firstValue("Content-Language")).hasValue("en");
    }

    // Spec: processing-progress / Requirement: Errores antes de abrir el flujo / Scenario: Fichero demasiado grande pidiendo el flujo
    @Test
    void ficheroDemasiadoGrandePidiendoElFlujo() throws Exception {
        byte[] content = Arrays.copyOf("%PDF-".getBytes(StandardCharsets.US_ASCII), 1025);

        HttpResponse<String> response = postFile(content, null, MediaType.TEXT_EVENT_STREAM_VALUE);

        assertThat(response.statusCode()).isEqualTo(413);
        JsonNode problem = problem(response);
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:docintel:problem:file-too-large");
        assertThat(problem.get("code").stringValue()).isEqualTo("TOO_LARGE");
    }
}
