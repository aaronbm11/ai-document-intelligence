package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/**
 * Aplicación arrancada en un puerto aleatorio de {@code 127.0.0.1} (Tomcat real) con un límite de 1 KB: MockMvc no
 * aplica los límites de multipart ni analiza el multipart como Tomcat. Se usa el {@code HttpClient} del JDK contra
 * {@code 127.0.0.1}, no {@code localhost}, que podría resolver a {@code ::1}. Ninguna petición llega al LLM.
 */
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
        HttpRequest request = HttpRequest.newBuilder(uri())
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> postFile(byte[] content) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"factura.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.writeBytes(content);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return post("multipart/form-data; boundary=" + BOUNDARY, body.toByteArray());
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
}
