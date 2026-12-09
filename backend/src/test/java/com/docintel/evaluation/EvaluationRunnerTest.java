package com.docintel.evaluation;

import static com.docintel.evaluation.EvaluationFakes.HAIKU;
import static com.docintel.evaluation.EvaluationFakes.OPUS;
import static com.docintel.evaluation.EvaluationFakes.SONNET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.document.DocumentStatus;
import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineStage;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.processing.TextSource;
import com.docintel.validation.ValidationDecision;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/** Bucle del ejecutor con el ejecutor de prueba: piloto, pasada completa, tope, fallos, reanudación e informe. */
class EvaluationRunnerTest {

    @TempDir
    Path temp;

    private EvaluationFakes.Fixture fixture() {
        return new EvaluationFakes.Fixture(EvaluationFakes.testDataset(temp.resolve("dataset")), temp.resolve("out"));
    }

    private static BigDecimal spent(EvaluationFakes.Fixture fixture) {
        return AttemptLog.totalSpent(fixture.out);
    }

    private static List<Attempt> finals(List<Attempt> attempts) {
        return attempts.stream().filter(Attempt::isFinal).toList();
    }

    private static ExtractionFailedException failure(ExtractionFailureReason reason, String model) {
        return new ExtractionFailedException(reason, "fallo de prueba",
                model == null ? null : EvaluationFakes.FakeFactory.metadata(model));
    }

    private static JsonNode json(Path file) throws Exception {
        return Json.parse(Files.readString(file));
    }

    private static String allFiles(Path directory) throws Exception {
        StringBuilder content = new StringBuilder();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.sorted().toList()) {
                content.append(Files.readString(file));
            }
        }
        return content.toString();
    }

    // Spec: model-evaluation / Requirement: Pipeline real con un extractor por modelo / Scenario: Piloto completa
    @Test
    void pilotoCompleta() {
        EvaluationFakes.Fixture fixture = fixture();

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(fixture.factory.extractionOrder()).containsExactly("inv-02 " + HAIKU, "inv-02 " + SONNET,
                "inv-02 " + OPUS, "dn-01 " + HAIKU, "dn-01 " + SONNET, "dn-01 " + OPUS);
        Map<String, Map<Integer, String>> texts = EvaluationFakes.texts(fixture.dataset);
        for (EvaluationFakes.Extraction extraction : fixture.factory.extractions) {
            assertThat(extraction.pageTexts()).isEqualTo(texts.get(extraction.docId()));
        }
        List<Attempt> attempts = fixture.attempts("r1");
        assertThat(attempts).hasSize(6).allMatch(Attempt::isFinal).allSatisfy(attempt -> {
            assertThat(attempt.kind()).isEqualTo(Attempt.Kind.COMPLETED);
            assertThat(attempt.outcome()).isEqualTo(PipelineOutcome.EXTRACTED);
            assertThat(attempt.status()).isEqualTo(DocumentStatus.VALID);
        });
        assertThat(spent(fixture)).isEqualByComparingTo("0.11076");
        assertThat(fixture.factory.forModel).containsExactly(HAIKU, SONNET, OPUS);
    }

    // Spec: model-evaluation / Requirement: Pipeline real con un extractor por modelo / Scenario: Pasada completa tras la piloto
    @Test
    void pasadaCompletaTrasLaPiloto() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");
        EvaluationFakes.Fixture second = new EvaluationFakes.Fixture(fixture.dataset, fixture.out);

        EvaluationRunner.RunResult result = second.run("--run=r1", "--phase=full", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(second.classifier.invocations).containsExactly("uns-01", "uns-01", "uns-01");
        assertThat(second.factory.extractions).isEmpty();
        List<Attempt> attempts = second.attempts("r1");
        assertThat(finals(attempts)).hasSize(9);
        assertThat(attempts.stream().filter(a -> a.docId().equals("uns-01")))
                .hasSize(3).allMatch(a -> a.outcome() == PipelineOutcome.UNSUPPORTED);
        assertThat(spent(second)).isEqualByComparingTo("0.11124");
    }

    // Spec: model-evaluation / Requirement: Ajustes iguales para los tres modelos / Scenario: Huella de la ejecución
    @Test
    void huellaDeLaEjecucion() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        JsonNode run = json(fixture.runDirectory("r1").resolve(RunFingerprint.FILE));

        assertThat(run.get("datasetVersion").stringValue()).isEqualTo("v1");
        assertThat(run.get("manifestSha256").stringValue())
                .isEqualTo(Hashing.sha256(Files.readAllBytes(fixture.dataset.resolve("manifest.json"))));
        assertThat(run.get("models").values()).extracting(JsonNode::stringValue).containsExactly(HAIKU, SONNET, OPUS);
        assertThat(run.get("classifierModel").stringValue()).isEqualTo(HAIKU);
        assertThat(run.get("provider").stringValue()).isEqualTo("anthropic");
        assertThat(run.get("effort").stringValue()).isEqualTo("low");
        assertThat(run.get("maxTokens").asInt()).isEqualTo(16000);
        assertThat(run.get("maxRetries").asInt()).isZero();
        assertThat(run.get("timeoutSeconds").asInt()).isEqualTo(600);
        assertThat(run.get("invoicePromptVersion").stringValue()).isEqualTo("v1");
        assertThat(run.get("deliveryNotePromptVersion").stringValue()).isEqualTo("v1");
        assertThat(run.get("promptsSha256").stringValue()).isEqualTo("0".repeat(64));
    }

    // Spec: model-evaluation / Requirement: Contenido de cada intento / Scenario: Intento guardado completo
    @Test
    void intentoGuardadoCompleto() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        JsonNode attempt = Files.readAllLines(fixture.runDirectory("r1").resolve(AttemptLog.FILE)).stream()
                .map(Json::parse)
                .filter(a -> a.get("docId").stringValue().equals("inv-02")
                        && a.get("model").stringValue().equals(SONNET))
                .findFirst().orElseThrow();

        assertThat(attempt.get("phase").stringValue()).isEqualTo("PILOT");
        assertThat(attempt.get("final").asBoolean()).isTrue();
        assertThat(attempt.get("recordedAt").stringValue()).endsWith("Z");
        assertThat(attempt.get("kind").stringValue()).isEqualTo("COMPLETED");
        assertThat(attempt.get("outcome").stringValue()).isEqualTo("EXTRACTED");
        assertThat(attempt.get("status").stringValue()).isEqualTo("VALID");
        assertThat(attempt.get("classification").get("candidates").values()).extracting(JsonNode::stringValue)
                .containsExactly("INVOICE");
        assertThat(attempt.get("classification").get("reason").stringValue()).isEqualTo("Motivo de prueba");
        assertThat(attempt.get("validation").get("decision").stringValue()).isEqualTo("VALID");
        assertThat(attempt.get("validation").get("findings").isEmpty()).isTrue();
        JsonNode number = attempt.get("extraction").get("number");
        JsonNode expected = json(fixture.dataset.resolve("inv-02.json")).get("extraction").get("number");
        assertThat(number).isEqualTo(expected);
        assertThat(attempt.get("extractionType").stringValue()).isEqualTo("INVOICE");
        assertThat(attempt.get("pages")).hasSize(1);
        assertThat(attempt.get("pages").get(0).get("source").stringValue()).isEqualTo(TextSource.NATIVE.name());
        assertThat(attempt.get("pages").get(0).get("chars").asInt()).isPositive();
        assertThat(attempt.get("warnings").isEmpty()).isTrue();
        JsonNode calls = attempt.get("calls");
        assertThat(calls).hasSize(2);
        assertThat(calls.get(0).get("stage").stringValue()).isEqualTo("CLASSIFICATION");
        assertThat(calls.get(0).get("model").stringValue()).isEqualTo(HAIKU);
        assertThat(calls.get(0).get("inputTokens").asInt()).isEqualTo(1100);
        assertThat(calls.get(0).get("outputTokens").asInt()).isEqualTo(100);
        assertThat(calls.get(0).get("latencyMillis").asInt()).isEqualTo(900);
        assertThat(calls.get(0).get("costUsd").decimalValue()).isEqualByComparingTo("0.00016");
        assertThat(calls.get(1).get("stage").stringValue()).isEqualTo("EXTRACTION");
        assertThat(calls.get(1).get("model").stringValue()).isEqualTo(SONNET);
        assertThat(calls.get(1).get("inputTokens").asInt()).isEqualTo(3000);
        assertThat(calls.get(1).get("outputTokens").asInt()).isEqualTo(1200);
        assertThat(calls.get(1).get("latencyMillis").asInt()).isEqualTo(4000);
        assertThat(calls.get(1).get("costUsd").decimalValue()).isEqualByComparingTo("0.018");
    }

    // Spec: model-evaluation / Requirement: Informe en Markdown y JSON / Scenario: Informe de la piloto con extracciones perfectas
    // Spec: model-evaluation / Requirement: Conclusión automática / Scenario: Conclusión entre modelos cercanos
    @Test
    void informeDeLaPilotoConExtraccionesPerfectas() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        JsonNode report = json(fixture.runDirectory("r1").resolve(ReportWriter.JSON));
        Map<String, String> costs = Map.of(HAIKU, "0.00212", SONNET, "0.03632", OPUS, "0.07232");
        Map<String, Integer> latencies = Map.of(HAIKU, 2000, SONNET, 4000, OPUS, 8000);
        assertThat(report.get("models")).hasSize(3);
        for (JsonNode model : report.get("models")) {
            String name = model.get("model").stringValue();
            for (String metric : List.of("classification", "fields", "lines", "decisionAgreement")) {
                assertThat(model.get(metric).get("percent").decimalValue()).as(name + " " + metric)
                        .isEqualByComparingTo("100.0");
            }
            assertThat(model.get("unsupportedQuotes").get("percent").decimalValue()).isEqualByComparingTo("0.0");
            assertThat(model.get("latencyMeanMillis").asInt()).isEqualTo(latencies.get(name));
            assertThat(model.get("latencyP90Millis").asInt()).isEqualTo(latencies.get(name));
            assertThat(model.get("totalCostUsd").decimalValue()).isEqualByComparingTo(costs.get(name));
        }
        assertThat(report.get("conclusion").stringValue()).isEqualTo(HAIKU);
        String markdown = Files.readString(fixture.runDirectory("r1").resolve(ReportWriter.MARKDOWN));
        for (String model : EvaluationRunner.MODELS) {
            assertThat(markdown).contains("| " + model + " | 100.0 %");
        }
        assertThat(markdown).contains("Conjunto común: 2 de 3").contains("Conjunto común de extracción: 2 de 3");
    }

    // Spec: model-evaluation / Requirement: Informe en Markdown y JSON / Scenario: Recalcular el informe sin gastar
    @Test
    void recalcularElInformeSinGastar() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");
        Path run = fixture.runDirectory("r1");
        String json = Files.readString(run.resolve(ReportWriter.JSON));
        String markdown = Files.readString(run.resolve(ReportWriter.MARKDOWN));
        Files.delete(run.resolve(ReportWriter.JSON));
        Files.delete(run.resolve(ReportWriter.MARKDOWN));
        EvaluationFakes.Fixture second = new EvaluationFakes.Fixture(fixture.dataset, fixture.out);

        EvaluationRunner.RunResult result = second.run("--run=r1", "--phase=report");

        assertThat(result.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(Files.readString(run.resolve(ReportWriter.JSON))).isEqualTo(json);
        assertThat(Files.readString(run.resolve(ReportWriter.MARKDOWN))).isEqualTo(markdown);
        assertThat(second.classifier.invocations).isEmpty();
        assertThat(second.factory.extractions).isEmpty();
    }

    // Spec: model-evaluation / Requirement: Informe en Markdown y JSON / Scenario: Informe de una ejecución inexistente
    @Test
    void informeDeUnaEjecucionInexistente() {
        EvaluationFakes.Fixture fixture = fixture();

        EvaluationRunner.RunResult result = fixture.run("--run=r9", "--phase=report");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("r9");
    }

    // Spec: model-evaluation / Requirement: Estado previo coherente / Scenario: Huella distinta al reanudar
    @Test
    void huellaDistintaAlReanudar() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");
        Path log = fixture.runDirectory("r1").resolve(AttemptLog.FILE);
        String before = Files.readString(log);
        EvaluationFakes.Fixture second = new EvaluationFakes.Fixture(fixture.dataset, fixture.out);
        second.factory.settings = EvaluationFakes.FakeFactory.settings(true, 0, "v2");

        EvaluationRunner.RunResult result = second.run("--run=r1", "--phase=full", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("invoicePromptVersion");
        assertThat(Files.readString(log)).isEqualTo(before);
        assertThat(second.classifier.invocations).isEmpty();
    }

    // Spec: model-evaluation / Requirement: Tope de gasto acumulado / Scenario: Parada por el tope en la piloto
    @Test
    void paradaPorElTopeEnLaPiloto() {
        EvaluationFakes.Fixture fixture = fixture();

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend",
                "--max-usd=0.30");

        assertThat(result.status()).isEqualTo(RunStatus.CAP_REACHED);
        assertThat(result.status().exitCode()).isEqualTo(3);
        assertThat(fixture.factory.extractionOrder()).containsExactly("inv-02 " + HAIKU, "inv-02 " + SONNET);
        assertThat(finals(fixture.attempts("r1"))).hasSize(2);
        assertThat(fixture.runDirectory("r1").resolve(ReportWriter.MARKDOWN)).exists();
        assertThat(fixture.runDirectory("r1").resolve(ReportWriter.JSON)).exists();
    }

    // Spec: model-evaluation / Requirement: Tope de gasto acumulado / Scenario: Gasto de otras ejecuciones
    @Test
    void gastoDeOtrasEjecuciones() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        Path r0 = Files.createDirectories(fixture.out.resolve("r0")).resolve(AttemptLog.FILE);
        AttemptLog.append(r0, TestAttempts.of("inv-02", HAIKU).cost("1.80").build());
        AttemptLog.append(r0, TestAttempts.of("dn-01", HAIKU).cost("2.00").build());

        EvaluationRunner.RunResult plan = fixture.run("--run=r1", "--phase=pilot");
        assertThat(plan.plan().orElseThrow().totalSpentUsd()).isEqualByComparingTo("3.80");

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend",
                "--max-usd=4.00");

        assertThat(result.status()).isEqualTo(RunStatus.CAP_REACHED);
        assertThat(fixture.factory.extractionOrder()).containsExactly("inv-02 " + HAIKU, "inv-02 " + SONNET);
        JsonNode report = json(fixture.runDirectory("r1").resolve(ReportWriter.JSON));
        assertThat(report.get("totalSpentUsd").decimalValue())
                .isEqualByComparingTo(new BigDecimal("3.80").add(new BigDecimal("0.01922")));
    }

    /** Tope igual al peor caso de (inv-02, Opus) más 0,01 USD. */
    private static String capJustAboveOpusWorstCase(EvaluationFakes.Fixture fixture) {
        long chars = EvaluationFakes.texts(fixture.dataset).get("inv-02").values().stream()
                .mapToLong(String::length).sum();
        return CostEstimate.worstCase(chars, fixture.factory.prices.get(OPUS), fixture.factory.prices.get(HAIKU),
                16_000).total().add(new BigDecimal("0.01")).toPlainString();
    }

    // Spec: model-evaluation / Requirement: Tope de gasto acumulado / Scenario: Tope superado por el siguiente documento
    @Test
    void elGastoDeLaEjecucionCuentaParaElTope() {
        EvaluationFakes.Fixture fixture = fixture();

        // Haiku y Sonnet gastan 0,01922 USD > 0,01: con ese gasto, el par de Opus ya no cabe en el tope.
        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend",
                "--max-usd=" + capJustAboveOpusWorstCase(fixture));

        assertThat(result.status()).isEqualTo(RunStatus.CAP_REACHED);
        assertThat(fixture.factory.extractionOrder()).containsExactly("inv-02 " + HAIKU, "inv-02 " + SONNET);
    }

    // Spec: model-evaluation / Requirement: Tope de gasto acumulado / Scenario: Tope superado por el siguiente documento
    // Spec: model-evaluation / Requirement: Coste imputado a llamadas sin metadatos / Scenario: Tiempo agotado sin metadatos con el peor caso imputado
    @Test
    void elGastoImputadoDeLaPropiaEjecucionCuentaParaElTope() {
        EvaluationFakes.Fixture fixture = fixture();
        String cap = capJustAboveOpusWorstCase(fixture);
        fixture.factory.fail("inv-02", HAIKU, () -> failure(ExtractionFailureReason.TIMEOUT, null));
        assertThat(fixture.run("--run=r1", "--phase=pilot", "--confirm-spend", "--max-usd=" + cap).status())
                .isEqualTo(RunStatus.INTERRUPTED);
        Attempt timeout = fixture.attempts("r1").getFirst();
        assertThat(timeout.isFinal()).isFalse();
        assertThat(timeout.imputedCostUsd()).isPositive();
        // El gasto previo (clasificación más el peor caso imputado) aún deja sitio para Opus.
        assertThat(spent(fixture)).isLessThan(new BigDecimal("0.01"));

        EvaluationFakes.Fixture second = new EvaluationFakes.Fixture(fixture.dataset, fixture.out);
        EvaluationRunner.RunResult result = second.run("--run=r1", "--phase=pilot", "--confirm-spend",
                "--max-usd=" + cap);

        assertThat(result.status()).isEqualTo(RunStatus.CAP_REACHED);
        assertThat(second.factory.extractionOrder()).containsExactly("inv-02 " + HAIKU, "inv-02 " + SONNET);
    }

    // Spec: model-evaluation / Requirement: Piloto y proyección de la pasada completa / Scenario: Proyección tras la piloto
    @Test
    void proyeccionTrasLaPiloto() {
        EvaluationFakes.Fixture fixture = fixture();

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        EvaluationRunner.Plan projection = result.projection().orElseThrow();
        assertThat(projection.phase()).isEqualTo(Phase.FULL);
        assertThat(projection.models()).allMatch(m -> m.pending() == 1);
        assertThat(projection.confirmCommand()).contains("--run=r1 --phase=full --confirm-spend");
        assertThat(fixture.outputText()).contains("Proyección de la fase full")
                .contains("--run=r1 --phase=full --confirm-spend");
        assertThat(fixture.classifier.invocations).doesNotContain("uns-01");
    }

    // Spec: model-evaluation / Requirement: Registro de intentos y reanudación / Scenario: Reanudación tras un corte
    @Test
    void reanudacionTrasUnCorte() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.fail("dn-01", SONNET, () -> failure(ExtractionFailureReason.TIMEOUT, null));

        EvaluationRunner.RunResult first = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(first.status()).isEqualTo(RunStatus.INTERRUPTED);
        assertThat(first.status().exitCode()).isEqualTo(4);
        List<Attempt> attempts = fixture.attempts("r1");
        assertThat(finals(attempts)).hasSize(4);
        assertThat(attempts.stream().filter(a -> !a.isFinal())).hasSize(1);
        Attempt interrupted = attempts.stream().filter(a -> !a.isFinal()).findFirst().orElseThrow();
        assertThat(interrupted.imputedCostUsd()).isPositive();

        EvaluationFakes.Fixture second = new EvaluationFakes.Fixture(fixture.dataset, fixture.out);
        EvaluationRunner.RunResult result = second.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(second.classifier.invocations).hasSize(2);
        assertThat(second.factory.extractionOrder()).containsExactly("dn-01 " + SONNET, "dn-01 " + OPUS);
        assertThat(finals(second.attempts("r1"))).hasSize(6);
    }

    // Spec: model-evaluation / Requirement: Fallos que dependen del modelo / Scenario: Respuesta no válida de un modelo
    @Test
    void respuestaNoValidaDeUnModelo() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.fail("inv-02", OPUS, () -> failure(ExtractionFailureReason.INVALID_RESPONSE, OPUS));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.COMPLETED);
        List<Attempt> attempts = fixture.attempts("r1");
        assertThat(finals(attempts)).hasSize(6);
        Attempt opus = attempts.stream().filter(a -> a.docId().equals("inv-02") && a.model().equals(OPUS))
                .findFirst().orElseThrow();
        assertThat(opus.kind()).isEqualTo(Attempt.Kind.FAILED);
        assertThat(opus.failureStage()).isEqualTo(PipelineStage.EXTRACTION);
        assertThat(opus.failureReason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertThat(opus.calls()).hasSize(2);
        assertThat(spent(fixture)).isEqualByComparingTo("0.11076");
    }

    // Spec: model-evaluation / Requirement: Acierto de la clasificación / Scenario: Fallo al extraer con la clasificación correcta
    @Test
    void falloAlExtraerConLaClasificacionCorrecta() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.fail("inv-02", HAIKU, () -> failure(ExtractionFailureReason.TRUNCATED, HAIKU));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.COMPLETED);
        Attempt haiku = fixture.attempts("r1").stream()
                .filter(a -> a.docId().equals("inv-02") && a.model().equals(HAIKU)).findFirst().orElseThrow();
        assertThat(haiku.isFinal()).isTrue();
        assertThat(haiku.kind()).isEqualTo(Attempt.Kind.FAILED);
        assertThat(haiku.failureStage()).isEqualTo(PipelineStage.EXTRACTION);
        assertThat(haiku.extractionType()).isEqualTo(DocumentType.INVOICE);
        JsonNode report = json(fixture.runDirectory("r1").resolve(ReportWriter.JSON));
        assertThat(report.get("commonExtractionSet").get("documents").values()).extracting(JsonNode::stringValue)
                .contains("inv-02");
        JsonNode invoice = report.get("documents").values().stream()
                .filter(d -> d.get("docId").stringValue().equals("inv-02")).findFirst().orElseThrow();
        JsonNode haikuDetail = invoice.get("models").get(0);
        assertThat(haikuDetail.get("model").stringValue()).isEqualTo(HAIKU);
        assertThat(haikuDetail.get("fieldResults").get("SIN_EXTRACCION").asInt()).isEqualTo(17);
        assertThat(report.get("models").get(0).get("classification").get("percent").decimalValue())
                .isEqualByComparingTo("100.0");
    }

    // Spec: model-evaluation / Requirement: Fallos que paran la ejecución / Scenario: Credenciales rechazadas
    @Test
    void credencialesRechazadas() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.classifier.failure = () -> failure(ExtractionFailureReason.AUTHENTICATION_FAILED, null);

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.ABORTED);
        assertThat(result.status().exitCode()).isEqualTo(5);
        assertThat(fixture.classifier.invocations).hasSize(1);
        assertThat(fixture.factory.extractions).isEmpty();
        assertThat(fixture.attempts("r1")).hasSize(1).noneMatch(Attempt::isFinal);
        assertThat(fixture.runDirectory("r1").resolve(ReportWriter.JSON)).exists();
    }

    // Spec: model-evaluation / Requirement: Fallos que paran la ejecución / Scenario: Rechazo de la petición al clasificar
    @Test
    void rechazoDeLaPeticionAlClasificar() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.classifier.failure = () -> failure(ExtractionFailureReason.REQUEST_REJECTED, null);

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.ABORTED);
        assertThat(fixture.factory.extractions).isEmpty();
        assertThat(fixture.attempts("r1")).hasSize(1).allSatisfy(attempt -> {
            assertThat(attempt.isFinal()).isFalse();
            assertThat(attempt.failureReason()).isEqualTo(ExtractionFailureReason.REQUEST_REJECTED);
        });
    }

    // Spec: model-evaluation / Requirement: Fallos que paran la ejecución / Scenario: Rechazo de la petición al extraer en la piloto
    @Test
    void rechazoDeLaPeticionAlExtraerEnLaPiloto() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.fail("inv-02", SONNET, () -> failure(ExtractionFailureReason.REQUEST_REJECTED, null));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.ABORTED);
        assertThat(fixture.factory.extractionOrder()).doesNotContain("inv-02 " + OPUS);
        List<Attempt> attempts = fixture.attempts("r1");
        assertThat(finals(attempts)).hasSize(1);
        assertThat(attempts.stream().filter(a -> !a.isFinal())).hasSize(1);
    }

    // Spec: model-evaluation / Requirement: Fallos que paran la ejecución / Scenario: Rechazo de la petición al extraer en la pasada completa
    @Test
    void rechazoDeLaPeticionAlExtraerEnLaPasadaCompleta() {
        Path dataset = EvaluationFakes.copyDataset(temp.resolve("dataset"), "inv-01", "inv-02", "dn-01", "uns-01");
        EvaluationFakes.Fixture pilot = new EvaluationFakes.Fixture(dataset, temp.resolve("out"));
        assertThat(pilot.run("--run=r1", "--phase=pilot", "--confirm-spend").status())
                .isEqualTo(RunStatus.COMPLETED);
        EvaluationFakes.Fixture fixture = new EvaluationFakes.Fixture(dataset, temp.resolve("out"));
        fixture.factory.fail("inv-01", HAIKU, () -> failure(ExtractionFailureReason.REQUEST_REJECTED, null));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=full", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.ABORTED);
        Attempt haiku = fixture.attempts("r1").stream()
                .filter(a -> a.docId().equals("inv-01") && a.model().equals(HAIKU)).findFirst().orElseThrow();
        assertThat(haiku.isFinal()).isFalse();
        assertThat(fixture.factory.extractionOrder()).containsExactly("inv-01 " + HAIKU);
    }

    // Spec: model-evaluation / Requirement: Registro ante errores inesperados / Scenario: Excepción inesperada durante un par
    @Test
    void excepcionInesperadaDuranteUnPar() {
        EvaluationFakes.Fixture fixture = fixture();
        IllegalStateException internal = new IllegalStateException("fallo interno");
        fixture.classifier.failure = () -> internal;

        assertThatThrownBy(() -> fixture.run("--run=r1", "--phase=pilot", "--confirm-spend")).isSameAs(internal);

        List<Attempt> attempts = fixture.attempts("r1");
        assertThat(attempts).hasSize(1);
        Attempt attempt = attempts.getFirst();
        assertThat(attempt.docId()).isEqualTo("inv-02");
        assertThat(attempt.model()).isEqualTo(HAIKU);
        assertThat(attempt.isFinal()).isFalse();
        assertThat(attempt.calls()).isEmpty();
        long chars = EvaluationFakes.texts(fixture.dataset).get("inv-02").values().stream()
                .mapToLong(String::length).sum();
        assertThat(attempt.imputedCostUsd()).isEqualByComparingTo(CostEstimate.worstCase(chars,
                fixture.factory.prices.get(HAIKU), fixture.factory.prices.get(HAIKU), 16_000).total());
    }

    // Spec: model-evaluation / Requirement: Resultados sin datos sensibles / Scenario: El mensaje del fallo no se guarda
    @Test
    void elMensajeDelFalloNoSeGuarda() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.fail("inv-02", OPUS, () -> new ExtractionFailedException(
                ExtractionFailureReason.REQUEST_REJECTED, "detalle-del-proveedor-123", null));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.ABORTED);
        assertThat(allFiles(fixture.runDirectory("r1"))).doesNotContain("detalle-del-proveedor-123");
        assertThat(fixture.outputText()).doesNotContain("detalle-del-proveedor-123");
        assertThat(fixture.attempts("r1")).filteredOn(a -> a.model().equals(OPUS))
                .extracting(Attempt::failureReason).containsExactly(ExtractionFailureReason.REQUEST_REJECTED);
    }

    @Test
    void laExtraccionGuardadaEsLaDeLaEtiqueta() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        for (Attempt attempt : fixture.attempts("r1")) {
            assertThat(attempt.extraction()).isEqualTo(RepoLabels.extraction(attempt.docId()));
            assertThat(attempt.validationDecision()).isEqualTo(ValidationDecision.VALID);
        }
    }
}
