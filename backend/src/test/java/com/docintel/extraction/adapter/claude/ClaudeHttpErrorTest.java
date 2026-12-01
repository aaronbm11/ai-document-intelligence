package com.docintel.extraction.adapter.claude;

import static com.docintel.extraction.DocumentType.INVOICE;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.InvoiceExtraction;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Errores HTTP y de red tras los reintentos del SDK, contra el servidor HTTP falso. */
class ClaudeHttpErrorTest extends FakeApiTestSupport {

    private static final Pattern X_RUNS = Pattern.compile("x+");

    private ExtractionFailedException extractInvoiceFailing(TestClaudeProperties properties) {
        ClaudeDocumentExtractor extractor = extractor(properties);
        return failure(() -> extractor.extract(INVOICE, invoicePages()));
    }

    private static int longestRunOfX(String text) {
        int longest = 0;
        Matcher matcher = X_RUNS.matcher(text);
        while (matcher.find()) {
            longest = Math.max(longest, matcher.group().length());
        }
        return longest;
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Límite de peticiones persistente
    @Test
    void limiteDePeticionesPersistente() {
        for (int i = 0; i < 3; i++) {
            api.enqueue(ClaudeResponses.error(429, "rate_limit_error", "Demasiadas peticiones"));
        }

        ExtractionFailedException failure = extractInvoiceFailing(testProperties().maxRetries(2));

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.RATE_LIMITED);
        assertThat(failure.reason().retryable()).isTrue();
        assertThat(failure.metadata()).isEmpty();
        assertThat(api.requestCount()).isEqualTo(3);
        assertThat(failure.getCause()).isNull();
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Error de servidor recuperado por los reintentos
    @Test
    void errorDeServidorRecuperadoPorLosReintentos() {
        api.enqueue(ClaudeResponses.error(503, "api_error", "No disponible"),
                ClaudeResponses.error(529, "overloaded_error", "Sobrecargado"),
                ClaudeResponses.invoice().response());

        ExtractionResult result = extractor(testProperties().maxRetries(2)).extract(INVOICE, invoicePages());

        assertThat(result).isInstanceOfSatisfying(InvoiceExtraction.class,
                invoice -> assertThat(invoice.number().value()).isEqualTo("F-2026/001"));
        assertThat(api.requestCount()).isEqualTo(3);
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Error de servidor persistente
    @Test
    void errorDeServidorPersistente() {
        for (int i = 0; i < 3; i++) {
            api.enqueue(ClaudeResponses.error(500, "api_error", "Error interno"));
        }

        ExtractionFailedException failure = extractInvoiceFailing(testProperties().maxRetries(2));

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.PROVIDER_UNAVAILABLE);
        assertThat(failure.reason().retryable()).isTrue();
        assertThat(failure.metadata()).isEmpty();
        assertThat(failure.getCause()).isNull();
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Clave rechazada
    @Test
    void claveRechazada() {
        api.enqueue(ClaudeResponses.error(401, "authentication_error", "invalid x-api-key"));

        ExtractionFailedException failure = extractInvoiceFailing(testProperties());

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.AUTHENTICATION_FAILED);
        assertThat(failure.reason().retryable()).isFalse();
        assertThat(failure.metadata()).isEmpty();
        assertThat(api.requestCount()).isEqualTo(1);
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Modelo inexistente
    @Test
    void modeloInexistente() {
        api.enqueue(ClaudeResponses.error(404, "not_found_error", "model: claude-inexistente-1"));

        ExtractionFailedException failure = extractInvoiceFailing(testProperties().model("claude-inexistente-1"));

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.REQUEST_REJECTED);
        assertThat(failure.metadata()).isEmpty();
        assertThat(failure.getMessage()).contains("404", "not_found_error", "model: claude-inexistente-1");
        assertThat(api.requestCount()).isEqualTo(1);
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Petición inválida
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void peticionInvalida(CapturedOutput output) {
        api.enqueue(ClaudeResponses.error(400, "invalid_request_error", "x".repeat(1000)));

        ExtractionFailedException failure = extractInvoiceFailing(testProperties());

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.REQUEST_REJECTED);
        assertThat(failure.reason().retryable()).isFalse();
        assertThat(failure.metadata()).isEmpty();
        assertThat(api.requestCount()).isEqualTo(1);
        assertThat(failure.getMessage()).contains("invalid_request_error");
        assertThat(longestRunOfX(failure.getMessage())).isEqualTo(300);
        assertThat(output.getAll()).contains("invalid_request_error");
        assertThat(longestRunOfX(output.getAll())).isLessThanOrEqualTo(300);
        for (String text : new String[] {failure.getMessage(), output.getAll()}) {
            assertThat(text).doesNotContain("sk-ant-test-0000", "Suministros Levante SL", "F-2026/001");
        }
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Tiempo agotado
    @Test
    void tiempoAgotado() {
        api.enqueue(ClaudeResponses.invoice().response().withDelay(Duration.ofSeconds(3)));
        ClaudeDocumentExtractor extractor =
                extractor(testProperties().timeout(Duration.ofMillis(500)).maxRetries(0));

        long start = System.nanoTime();
        ExtractionFailedException failure = failure(() -> extractor.extract(INVOICE, invoicePages()));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.TIMEOUT);
        assertThat(failure.reason().retryable()).isTrue();
        assertThat(failure.metadata()).isEmpty();
        assertThat(elapsed).isLessThan(Duration.ofSeconds(3));
        assertThat(failure.getCause()).isNull();
    }

    // Spec: claude-extraction / Requirement: Errores HTTP y de red / Scenario: Conexión rechazada
    @Test
    void conexionRechazada() throws IOException {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            freePort = socket.getLocalPort();
        }

        ExtractionFailedException failure = extractInvoiceFailing(
                testProperties().baseUrl("http://127.0.0.1:" + freePort).maxRetries(0));

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.PROVIDER_UNAVAILABLE);
        assertThat(failure.metadata()).isEmpty();
        assertThat(failure.getCause()).isNull();
    }

    // Spec: claude-extraction / Requirement: Clave API / Scenario: Clave fuera de logs y mensajes
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void claveFueraDeLogsYMensajes(CapturedOutput output) {
        api.enqueue(ClaudeResponses.error(401, "authentication_error", "invalid x-api-key"));

        ExtractionFailedException failure = extractInvoiceFailing(testProperties());

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.AUTHENTICATION_FAILED);
        assertThat(output.getAll()).doesNotContain("sk-ant-test-0000");
        assertThat(failure.getMessage()).doesNotContain("sk-ant-test-0000");
    }
}
