package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.docintel.BackendApplication;
import com.docintel.PostgresTestcontainer;
import com.docintel.document.PersistenceFixtures;
import com.docintel.document.PipelineFixtures;
import com.docintel.document.api.EventReader.Event;
import com.docintel.extraction.ClassifierOutput;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.LlmModel;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.JsonNode;

/**
 * Flujo de eventos con «el servidor real»: Tomcat en un puerto aleatorio, PostgreSQL de Testcontainers y un clasificador
 * y un extractor falsos. Las esperas usan señales con un máximo de {@value #MAX_WAIT_SECONDS} s. El límite asíncrono de
 * 200 ms se aplica a toda la clase: ningún flujo debe notarlo. Ningún test llama a un LLM real.
 */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"docintel.extraction.claude.api-key=", "spring.mvc.async.request-timeout=200ms",
                "spring.datasource.hikari.maximum-pool-size=3"})
@Timeout(60)
class RealServerProgressTest {

    private static final int MAX_WAIT_SECONDS = 10;
    private static final String BOUNDARY = "limite-de-test-7d1f";
    private static final FakeLlm LLM = new FakeLlm();

    /** Clasificador y extractor del test en curso, con sus invocaciones. Por defecto montan «la factura completa». */
    private static final class FakeLlm {

        private final AtomicInteger classifications = new AtomicInteger();
        private final AtomicInteger extractions = new AtomicInteger();
        private volatile DocumentClassifier classifier;
        private volatile DocumentExtractor extractor;

        void reset() {
            classifications.set(0);
            extractions.set(0);
            classifier = PersistenceFixtures.invoiceClassifier();
            extractor = PersistenceFixtures.invoiceExtractor();
        }

        /** Ejecuta {@code action} antes de clasificar como hasta ahora. */
        void beforeClassifying(Runnable action) {
            DocumentClassifier delegate = classifier;
            classifier = new DocumentClassifier() {
                @Override
                public ClassifierOutput classify(Map<Integer, String> pageTexts) {
                    action.run();
                    return delegate.classify(pageTexts);
                }

                @Override
                public Optional<LlmModel> model() {
                    return delegate.model();
                }
            };
        }

        /** Ejecuta {@code action} antes de extraer como hasta ahora. */
        void beforeExtracting(Runnable action) {
            DocumentExtractor delegate = extractor;
            extractor = new DocumentExtractor() {
                @Override
                public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
                    action.run();
                    return delegate.extract(type, pageTexts);
                }

                @Override
                public Optional<LlmModel> model() {
                    return delegate.model();
                }
            };
        }
    }

    @TestConfiguration
    static class FakeLlmConfiguration {

        @Bean
        @Primary
        DocumentClassifier fakeClassifier() {
            return new DocumentClassifier() {
                @Override
                public ClassifierOutput classify(Map<Integer, String> pageTexts) {
                    LLM.classifications.incrementAndGet();
                    return LLM.classifier.classify(pageTexts);
                }

                @Override
                public Optional<LlmModel> model() {
                    return LLM.classifier.model();
                }
            };
        }

        @Bean
        @Primary
        DocumentExtractor fakeExtractor() {
            return new DocumentExtractor() {
                @Override
                public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
                    LLM.extractions.incrementAndGet();
                    return LLM.extractor.extract(type, pageTexts);
                }

                @Override
                public Optional<LlmModel> model() {
                    return LLM.extractor.model();
                }
            };
        }
    }

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE document CASCADE");
        LLM.reset();
    }

    @AfterEach
    void closeClient() {
        client.shutdownNow();
    }

    // --- Peticiones y señales ---

    private static byte[] multipart(byte[] pdf) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"factura.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.writeBytes(pdf);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return body.toByteArray();
    }

    private static HttpRequest request(int port, byte[] pdf, String accept, String acceptLanguage) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/documents"))
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("Accept", accept)
                .header("Accept-Language", acceptLanguage)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipart(pdf)))
                .build();
    }

    /** Pide el flujo y devuelve el lector en cuanto llegan las cabeceras, con los eventos todavía por llegar. */
    private EventReader open(int port, byte[] pdf) throws Exception {
        HttpResponse<InputStream> response = client.send(request(port, pdf, "text/event-stream", "es"),
                HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("text/event-stream");
        return EventReader.of(response.body());
    }

    /** Pide el flujo y lo lee hasta que el servidor lo cierra. */
    private List<Event> stream(byte[] pdf) throws Exception {
        HttpResponse<String> response = client.send(request(port, pdf, "text/event-stream", "es"),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return EventReader.parse(response.body());
    }

    private static void waitFor(CountDownLatch signal) {
        try {
            if (!signal.await(MAX_WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("no ha llegado la señal en " + MAX_WAIT_SECONDS + " s");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode assertCreated(Event event) {
        assertThat(event.name()).isEqualTo("document");
        assertThat(event.data().get("created").booleanValue()).isTrue();
        return event.data();
    }

    // --- Escenarios ---

    // Spec: processing-progress / Requirement: Un único evento final / Scenario: Error de Java durante la clasificación
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void errorDeJavaDuranteLaClasificacion(CapturedOutput output) throws Exception {
        LLM.beforeClassifying(() -> {
            throw new StackOverflowError();
        });

        List<Event> events = stream(PipelineFixtures.invoicePdf());

        assertThat(events).hasSize(3);
        assertThat(events.get(0).step()).isEqualTo("PDF_READING");
        assertThat(events.get(1).step()).isEqualTo("CLASSIFICATION");
        assertThat(events.get(2).name()).isEqualTo("error");
        assertThat(events.get(2).data().get("status").intValue()).isEqualTo(500);
        assertThat(events.get(2).data().get("type").stringValue())
                .isEqualTo("urn:docintel:problem:internal-error");

        // Spec: processing-progress / Requirement: Evento final con el error
        // Mismo Problem Details y mismo registro que la respuesta JSON.
        HttpResponse<String> json = client.send(
                request(port, PipelineFixtures.invoicePdf(), "application/json", "es"),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(json.statusCode()).isEqualTo(500);
        assertThat(events.get(2).data()).isEqualTo(DocumentControllerTest.MAPPER.readTree(json.body()));
        String prefix = "Error interno al procesar la petición: ";
        List<String> logged = output.getAll().lines().filter(line -> line.contains(prefix))
                .map(line -> line.substring(line.indexOf(prefix))).toList();
        assertThat(logged).hasSize(2);
        assertThat(logged.get(0)).isEqualTo(logged.get(1));
    }

    // Spec: processing-progress / Requirement: Eventos en directo / Scenario: Cada paso espera a que el cliente lo haya visto
    @Test
    void cadaPasoEsperaAQueElClienteLoHayaVisto() throws Exception {
        CountDownLatch classificationSeen = new CountDownLatch(1);
        CountDownLatch extractionSeen = new CountDownLatch(1);
        LLM.beforeClassifying(() -> waitFor(classificationSeen));
        LLM.beforeExtracting(() -> waitFor(extractionSeen));

        EventReader events = open(port, PipelineFixtures.invoicePdf());

        assertThat(events.next().step()).isEqualTo("PDF_READING");
        assertThat(events.next().step()).isEqualTo("CLASSIFICATION");
        classificationSeen.countDown();
        assertThat(events.next().step()).isEqualTo("EXTRACTION");
        extractionSeen.countDown();
        assertThat(events.next().step()).isEqualTo("VALIDATION");
        assertCreated(events.next());
        assertThat(events.next()).isNull();
    }

    // Spec: processing-progress / Requirement: Eventos en directo / Scenario: Procesado más largo que el límite asíncrono
    @Test
    void procesadoMasLargoQueElLimiteAsincrono() throws Exception {
        LLM.beforeClassifying(() -> {
            try {
                Thread.sleep(Duration.ofSeconds(1));
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });

        List<Event> events = stream(PipelineFixtures.invoicePdf());

        assertCreated(events.getLast());
    }

    // Spec: processing-progress / Requirement: Cliente que se desconecta / Scenario: Desconexión durante la clasificación
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void desconexionDuranteLaClasificacion(CapturedOutput output) throws Exception {
        byte[] pdf = PipelineFixtures.invoicePdf();
        CountDownLatch disconnected = new CountDownLatch(1);
        LLM.beforeClassifying(() -> waitFor(disconnected));
        int start = output.getAll().length();

        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(MAX_WAIT_SECONDS * 1000);
            // Al cerrar se envía un RST: la siguiente escritura del servidor falla seguro.
            socket.setSoLinger(true, 0);
            byte[] body = multipart(pdf);
            socket.getOutputStream().write(("POST /api/documents HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    + "Accept: text/event-stream\r\nContent-Type: multipart/form-data; boundary=" + BOUNDARY + "\r\n"
                    + "Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(body);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String line = reader.readLine();
            while (line != null && !line.contains("\"CLASSIFICATION\"")) {
                line = reader.readLine();
            }
            assertThat(line).isNotNull();
        }
        disconnected.countDown();
        await().atMost(Duration.ofSeconds(MAX_WAIT_SECONDS)).until(
                () -> jdbc.queryForObject("SELECT count(*) FROM document", Integer.class) == 1);
        List<Event> second = stream(pdf);

        assertThat(second).hasSize(1);
        assertThat(second.getFirst().name()).isEqualTo("document");
        assertThat(second.getFirst().data().get("created").booleanValue()).isFalse();
        assertThat(second.getFirst().data().at("/document/status").stringValue()).isEqualTo("VALID");
        assertThat(LLM.classifications).hasValue(1);
        assertThat(LLM.extractions).hasValue(1);
        String log = output.getAll().substring(start);
        String notice = "El cliente cerró el flujo de eventos; el procesado continúa";
        assertThat(log).containsOnlyOnce(notice).doesNotContain("ERROR", "IOException", "\tat ");
        assertThat(log.lines().filter(line -> line.contains(notice))).singleElement().asString().contains(" INFO ");
    }

    // Spec: processing-progress / Requirement: Flujos simultáneos / Scenario: Dos subidas a la vez en dos idiomas
    @Test
    void dosSubidasALaVezEnDosIdiomas() throws Exception {
        CyclicBarrier bothClassifying = new CyclicBarrier(2);
        LLM.beforeClassifying(() -> {
            try {
                bothClassifying.await(MAX_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            throw new ExtractionFailedException(ExtractionFailureReason.TIMEOUT, "sin respuesta", null);
        });

        CompletableFuture<HttpResponse<String>> spanish = client.sendAsync(
                request(port, PipelineFixtures.invoicePdf(), "text/event-stream", "es"),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        CompletableFuture<HttpResponse<String>> english = client.sendAsync(
                request(port, PipelineFixtures.deliveryNotePdf(), "text/event-stream", "en"),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        assertTimeout(spanish, "Tiempo agotado con el proveedor de LLM");
        assertTimeout(english, "LLM provider timeout");
    }

    private static void assertTimeout(CompletableFuture<HttpResponse<String>> response, String title)
            throws Exception {
        List<Event> events = EventReader.parse(response.get(2 * MAX_WAIT_SECONDS, TimeUnit.SECONDS).body());
        assertThat(events).hasSize(3);
        assertThat(events.get(0).step()).isEqualTo("PDF_READING");
        assertThat(events.get(1).step()).isEqualTo("CLASSIFICATION");
        assertThat(events.get(2).name()).isEqualTo("error");
        assertThat(events.get(2).data().get("status").intValue()).isEqualTo(504);
        assertThat(events.get(2).data().get("title").stringValue()).isEqualTo(title);
    }

    /**
     * Aplicación propia de la parada, con la base de datos por propiedades: si importara {@link PostgresTestcontainer},
     * al cerrarse pararía el contenedor de toda la suite.
     */
    private static ConfigurableApplicationContext startOwnApplication() {
        return new SpringApplicationBuilder(BackendApplication.class, FakeLlmConfiguration.class)
                .run("--server.port=0", "--docintel.extraction.claude.api-key=",
                        "--spring.datasource.hikari.maximum-pool-size=3",
                        "--spring.datasource.url=" + PostgresTestcontainer.POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + PostgresTestcontainer.POSTGRES.getUsername(),
                        "--spring.datasource.password=" + PostgresTestcontainer.POSTGRES.getPassword());
    }

    // Spec: processing-progress / Requirement: Parada con un procesado en curso / Scenario: Parada durante la clasificación
    @Test
    void paradaDuranteLaClasificacion() throws Exception {
        JdbcTemplate database = new JdbcTemplate(new DriverManagerDataSource(
                PostgresTestcontainer.POSTGRES.getJdbcUrl(), PostgresTestcontainer.POSTGRES.getUsername(),
                PostgresTestcontainer.POSTGRES.getPassword()));
        CountDownLatch closing = new CountDownLatch(1);
        LLM.beforeClassifying(() -> waitFor(closing));

        try (ConfigurableApplicationContext application = startOwnApplication()) {
            application.addApplicationListener(event -> {
                if (event instanceof ContextClosedEvent) {
                    closing.countDown();
                }
            });
            int ownPort = application.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            EventReader events = open(ownPort, PipelineFixtures.invoicePdf());
            assertThat(events.next().step()).isEqualTo("PDF_READING");
            assertThat(events.next().step()).isEqualTo("CLASSIFICATION");
            CompletableFuture<Void> closed = CompletableFuture.runAsync(application::close);

            List<Event> remaining = events.remaining();
            closed.get(40, TimeUnit.SECONDS);

            assertThat(remaining.subList(0, remaining.size() - 1)).extracting(Event::step)
                    .containsExactly("EXTRACTION", "VALIDATION");
            JsonNode document = assertCreated(remaining.getLast());
            assertThat(database.queryForList("SELECT id::text FROM document", String.class))
                    .containsExactly(document.at("/document/id").stringValue());
        } finally {
            database.execute("TRUNCATE document CASCADE");
        }
    }
}
