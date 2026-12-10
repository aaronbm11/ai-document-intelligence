package com.docintel.evaluation;

import static com.docintel.evaluation.EvaluationFakes.HAIKU;
import static com.docintel.evaluation.EvaluationFakes.OPUS;
import static com.docintel.evaluation.EvaluationFakes.SONNET;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.PipelineStage;
import com.docintel.extraction.ExtractionFailureReason;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Plan sin confirmación y comprobaciones antes de gastar del ejecutor. */
class EvaluationRunnerChecksTest {

    @TempDir
    Path temp;

    private EvaluationFakes.Fixture fixture() {
        return new EvaluationFakes.Fixture(EvaluationFakes.testDataset(temp.resolve("dataset")), temp.resolve("out"));
    }

    private static void assertNoCalls(EvaluationFakes.Fixture fixture) {
        assertThat(fixture.classifier.invocations).isEmpty();
        assertThat(fixture.factory.extractions).isEmpty();
    }

    // Spec: model-evaluation / Requirement: Plan sin confirmación / Scenario: Plan de la piloto
    @Test
    void planDeLaPiloto() {
        EvaluationFakes.Fixture fixture = fixture();

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot");

        assertThat(result.status()).isEqualTo(RunStatus.PLANNED);
        EvaluationRunner.Plan plan = result.plan().orElseThrow();
        assertThat(plan.models()).extracting(EvaluationRunner.ModelPlan::model).containsExactly(HAIKU, SONNET, OPUS);
        for (EvaluationRunner.ModelPlan model : plan.models()) {
            assertThat(model.pending()).isEqualTo(2);
            assertThat(model.expectedUsd()).isPositive();
            assertThat(model.worstCaseUsd()).isPositive();
        }
        assertThat(plan.totalSpentUsd()).isEqualByComparingTo("0");
        assertThat(plan.capUsd()).isEqualByComparingTo("4.00");
        assertThat(plan.confirmCommand()).contains("--run=r1 --phase=pilot --confirm-spend");
        assertThat(fixture.outputText()).contains("--run=r1 --phase=pilot --confirm-spend");
        assertNoCalls(fixture);
        assertThat(fixture.factory.forModel).isEmpty();
        assertThat(fixture.out).doesNotExist();
    }

    // Spec: model-evaluation / Requirement: Plan sin confirmación / Scenario: Plan sin clave
    @Test
    void planSinClave() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.settings = EvaluationFakes.FakeFactory.settings(false, 0, "v1");

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=full");

        assertThat(result.status()).isEqualTo(RunStatus.PLANNED);
        assertThat(result.plan().orElseThrow().keyConfigured()).isFalse();
        assertThat(result.plan().orElseThrow().models()).allMatch(m -> m.pending() == 3);
        assertThat(fixture.outputText()).contains("no configurada");
    }

    // Spec: model-evaluation / Requirement: Comprobaciones antes de gastar / Scenario: Sin clave
    @Test
    void sinClave() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.settings = EvaluationFakes.FakeFactory.settings(false, 0, "v1");

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.status().exitCode()).isEqualTo(2);
        assertThat(result.message()).contains("ANTHROPIC_API_KEY");
        assertThat(fixture.runDirectory("r1")).doesNotExist();
        assertNoCalls(fixture);
    }

    // Spec: model-evaluation / Requirement: Llamadas sin reintentos en la evaluación / Scenario: Reintentos del SDK activados
    @Test
    void reintentosDelSdkActivados() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.settings = EvaluationFakes.FakeFactory.settings(true, 2, "v1");

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("max-retries");
        assertNoCalls(fixture);
    }

    // Spec: model-evaluation / Requirement: Comprobaciones antes de gastar / Scenario: Modelo sin precio
    @Test
    void modeloSinPrecio() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.factory.prices.remove(SONNET);

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains(SONNET);
        assertNoCalls(fixture);
    }

    @Test
    void clasificadorSinModelo() {
        EvaluationFakes.Fixture fixture = fixture();
        fixture.classifier.model = java.util.Optional.empty();

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("clasificador");
        assertNoCalls(fixture);
    }

    // Spec: model-evaluation / Requirement: Comprobaciones antes de gastar / Scenario: Escaneado sin OCR
    @Test
    void escaneadoSinOcr() {
        Path dataset = EvaluationFakes.copyDataset(temp.resolve("dataset"), "inv-02", "dn-01", "uns-01", "inv-10");
        EvaluationFakes.Fixture fixture = new EvaluationFakes.Fixture(dataset, temp.resolve("out"));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=full", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("inv-10").contains("OCR");
        assertNoCalls(fixture);
    }

    // Spec: model-evaluation / Requirement: Comprobaciones antes de gastar / Scenario: Escaneado sin OCR
    @Test
    void escaneadoSinOcrFueraDeLaPiloto() {
        Path dataset = EvaluationFakes.copyDataset(temp.resolve("dataset"), "inv-02", "dn-01", "uns-01", "inv-10");
        EvaluationFakes.Fixture fixture = new EvaluationFakes.Fixture(dataset, temp.resolve("out"));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("inv-10").contains("OCR");
        assertNoCalls(fixture);
        assertThat(fixture.runDirectory("r1")).doesNotExist();
    }

    private static Attempt completed(String docId, String model) {
        return TestAttempts.of(docId, model).extracted(RepoLabels.extraction(docId),
                com.docintel.validation.ValidationDecision.VALID).cost("0.01").build();
    }

    // Spec: model-evaluation / Requirement: Estado previo coherente / Scenario: Pasada completa sin piloto terminada
    @Test
    void pasadaCompletaSinPilotoTerminada() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        Path log = Files.createDirectories(fixture.runDirectory("r1")).resolve(AttemptLog.FILE);
        for (String model : EvaluationRunner.MODELS) {
            AttemptLog.append(log, completed("inv-02", model));
        }
        AttemptLog.append(log, completed("dn-01", HAIKU));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=full", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("piloto");
        assertNoCalls(fixture);
    }

    // Spec: model-evaluation / Requirement: Estado previo coherente / Scenario: Piloto con un fallo definitivo
    @Test
    void pilotoConUnFalloDefinitivo() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        Path log = Files.createDirectories(fixture.runDirectory("r1")).resolve(AttemptLog.FILE);
        for (String id : List.of("inv-02", "dn-01")) {
            for (String model : EvaluationRunner.MODELS) {
                AttemptLog.append(log, id.equals("dn-01") && model.equals(OPUS)
                        ? TestAttempts.of(id, model).failed(PipelineStage.EXTRACTION,
                                ExtractionFailureReason.TRUNCATED).build()
                        : completed(id, model));
            }
        }
        assertThat(AttemptLog.read(log).attempts()).hasSize(6).allMatch(Attempt::isFinal);

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=full", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("piloto");
        assertNoCalls(fixture);
    }

    // Spec: model-evaluation / Requirement: Estado previo coherente / Scenario: Línea dañada en otra ejecución
    @Test
    void lineaDanadaEnOtraEjecucion() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        Path log = Files.createDirectories(fixture.out.resolve("r0")).resolve(AttemptLog.FILE);
        AttemptLog.append(log, completed("inv-02", HAIKU));
        Files.writeString(log, "no es json\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        AttemptLog.append(log, completed("dn-01", HAIKU));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=pilot", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("r0");
        assertNoCalls(fixture);
    }

    // Spec: model-evaluation / Requirement: Registro de intentos y reanudación / Scenario: Línea dañada en medio
    @Test
    void lineaDanadaEnMedio() throws Exception {
        EvaluationFakes.Fixture fixture = fixture();
        Path log = Files.createDirectories(fixture.runDirectory("r1")).resolve(AttemptLog.FILE);
        AttemptLog.append(log, completed("inv-02", HAIKU));
        Files.writeString(log, "no es json\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        AttemptLog.append(log, completed("inv-02", SONNET));

        EvaluationRunner.RunResult result = fixture.run("--run=r1", "--phase=full", "--confirm-spend");

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertNoCalls(fixture);
    }

    @Test
    void datasetQueNoSePuedeCargar() {
        EvaluationFakes.Fixture fixture = fixture();
        EvaluationRunner.RunResult result = fixture.runner.run(EvaluationCommand.parse(List.of("--run=r1",
                "--phase=pilot", "--confirm-spend", "--dataset=" + temp.resolve("no-existe"),
                "--out=" + fixture.out)));

        assertThat(result.status()).isEqualTo(RunStatus.REFUSED);
        assertThat(result.message()).contains("dataset");
        assertNoCalls(fixture);
    }
}
