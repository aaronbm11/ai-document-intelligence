package com.docintel.evaluation.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.evaluation.EvaluationFakesAccess;
import com.docintel.extraction.DocumentExtractorFactory;
import com.docintel.extraction.adapter.claude.ClaudeResponses;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/** Lanzador de la evaluación con Spring, siempre contra el servidor HTTP falso local. */
class EvaluationApplicationTest {

    private static final String KEY = "sk-ant-test-0000";

    // Spec: model-evaluation / Requirement: Contexto aislado de la demo / Scenario: Contexto de la evaluación sin base de datos ni servidor web
    @Test
    void contextoDeLaEvaluacionSinBaseDeDatosNiServidorWeb(@TempDir Path temp) {
        Path dataset = EvaluationFakesAccess.testDataset(temp.resolve("dataset"));
        Path out = temp.resolve("out");
        try (FakeAnthropicApi api = new FakeAnthropicApi()) {
            ConfigurableApplicationContext context = EvaluationAppTestSupport.start(Map.of(
                            EvaluationAppTestSupport.BASE_URL, api.baseUrl(),
                            "docintel.extraction.claude.api-key", KEY,
                            "spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/nada"),
                    "--run=prueba", "--phase=pilot", "--dataset=" + dataset, "--out=" + out);

            assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
            assertThat(context).isNotInstanceOf(WebServerApplicationContext.class);
            assertThat(SpringApplication.exit(context)).isZero();
            assertThat(api.requestCount()).isZero();
            assertThat(out).doesNotExist();
        }
    }

    // Spec: model-evaluation / Requirement: Llamadas sin reintentos en la evaluación / Scenario: Reintentos desactivados y tiempo máximo en la evaluación
    @Test
    void reintentosDesactivadosYTiempoMaximoEnLaEvaluacion() throws Exception {
        try (FakeAnthropicApi api = new FakeAnthropicApi()) {
            ConfigurableApplicationContext context =
                    EvaluationAppTestSupport.start(Map.of(EvaluationAppTestSupport.BASE_URL, api.baseUrl()));
            try {
                DocumentExtractorFactory factory = context.getBean(DocumentExtractorFactory.class);
                assertThat(factory.settings().maxRetries()).isZero();
                assertThat(factory.settings().timeout()).isEqualTo(Duration.ofSeconds(600));
                // Sin argumentos, la orden no es válida: código 2 y ninguna llamada.
                assertThat(SpringApplication.exit(context)).isEqualTo(2);
            } finally {
                context.close();
            }
            assertThat(api.requestCount()).isZero();
        }
        try (InputStream properties = getClass().getResourceAsStream("/application-evaluation.properties")) {
            List<String> lines = new String(properties.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
            assertThat(lines).containsExactly("docintel.extraction.claude.max-retries=0",
                    "docintel.extraction.claude.timeout=600s");
        }
    }

    // Spec: model-evaluation / Requirement: Resultados sin datos sensibles / Scenario: Sin clave ni rutas absolutas
    @Test
    void sinClaveNiRutasAbsolutas(@TempDir Path temp) throws Exception {
        Path dataset = EvaluationFakesAccess.copyDataset(temp.resolve("dataset"), "inv-02").toAbsolutePath();
        Path out = temp.resolve("out").toAbsolutePath();
        try (FakeAnthropicApi api = new FakeAnthropicApi()) {
            for (String model : List.of("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5")) {
                api.enqueue(ClaudeResponses.classification().response(),
                        ClaudeResponses.invoice().model(model).response());
            }
            ConfigurableApplicationContext context = EvaluationAppTestSupport.start(Map.of(
                            EvaluationAppTestSupport.BASE_URL, api.baseUrl(),
                            "docintel.extraction.claude.api-key", KEY),
                    "--run=prueba", "--phase=pilot", "--confirm-spend", "--dataset=" + dataset, "--out=" + out);

            assertThat(SpringApplication.exit(context)).isZero();
            assertThat(api.requestCount()).isEqualTo(6);
        }
        Path run = out.resolve("prueba");
        for (String file : List.of("run.json", "attempts.jsonl", "report.json", "report.md")) {
            String content = Files.readString(run.resolve(file));
            assertThat(content).as(file).doesNotContain(KEY).doesNotContain(dataset.toString())
                    .doesNotContain(out.toString()).doesNotContain(temp.toString());
        }
    }

    // Spec: model-evaluation / Requirement: Llamadas sin reintentos en la evaluación / Scenario: Reintentos desactivados y tiempo máximo en la evaluación
    @Test
    void unErrorDelServidorNoSeReintenta(@TempDir Path temp) {
        Path dataset = EvaluationFakesAccess.copyDataset(temp.resolve("dataset"), "inv-02");
        try (FakeAnthropicApi api = new FakeAnthropicApi()) {
            api.enqueue(ClaudeResponses.error(500, "api_error", "error de prueba"),
                    ClaudeResponses.classification().response());
            ConfigurableApplicationContext context = EvaluationAppTestSupport.start(Map.of(
                            EvaluationAppTestSupport.BASE_URL, api.baseUrl(),
                            "docintel.extraction.claude.api-key", KEY),
                    "--run=prueba", "--phase=pilot", "--confirm-spend", "--dataset=" + dataset,
                    "--out=" + temp.resolve("out"));

            // INTERRUPTED: código de salida 4, tras una sola petición.
            assertThat(SpringApplication.exit(context)).isEqualTo(4);
            assertThat(api.requestCount()).isEqualTo(1);
        }
    }

    // Spec: model-evaluation / Requirement: Tests de la evaluación sin LLM real / Scenario: Base-url que no es de bucle local
    @Test
    void baseUrlQueNoEsDeBucleLocal() {
        assertThatThrownBy(() -> EvaluationAppTestSupport.start(
                Map.of(EvaluationAppTestSupport.BASE_URL, "https://api.anthropic.com"), "--run=r1", "--phase=pilot"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("127.0.0.1");
        assertThatThrownBy(() -> EvaluationAppTestSupport.start(Map.of(), "--run=r1", "--phase=pilot"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("127.0.0.1");
        assertThatThrownBy(() -> EvaluationAppTestSupport.start(
                Map.of(EvaluationAppTestSupport.BASE_URL, "http://127.0.0.1.example.com"), "--run=r1"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("127.0.0.1");
    }

    @Test
    void argumentosNoValidosDanElCodigoDos(@TempDir Path temp) {
        try (FakeAnthropicApi api = new FakeAnthropicApi()) {
            ConfigurableApplicationContext context = EvaluationAppTestSupport.start(
                    Map.of(EvaluationAppTestSupport.BASE_URL, api.baseUrl()), "--run=r1", "--phase=todo");
            assertThat(SpringApplication.exit(context)).isEqualTo(2);
            ConfigurableApplicationContext refused = EvaluationAppTestSupport.start(
                    Map.of(EvaluationAppTestSupport.BASE_URL, api.baseUrl()), "--run=r9", "--phase=report",
                    "--out=" + temp);
            assertThat(SpringApplication.exit(refused)).isEqualTo(2);
            assertThat(api.requestCount()).isZero();
        }
    }
}
