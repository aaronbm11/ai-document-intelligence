package com.docintel.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.document.LlmCall;
import com.docintel.document.LlmUsage;
import com.docintel.document.PipelineResult;
import com.docintel.document.PipelineStage;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Registro de intentos, lectura tolerante, gasto acumulado y coste imputado. */
class AttemptLogTest {

    private static Attempt attempt(String docId, String model) {
        return TestAttempts.of(docId, model).cost("0.01").build();
    }

    @Test
    void escribirYLeerDaLosMismosIntentos(@TempDir Path run) {
        Path file = run.resolve(AttemptLog.FILE);
        Attempt first = TestAttempts.of("inv-02", "claude-haiku-5-5")
                .call(PipelineStage.CLASSIFICATION, "claude-haiku-5-5", 1100, 100, 900, "0.00016").build();
        Attempt second = TestAttempts.of("dn-01", "claude-opus-5-5")
                .failed(PipelineStage.EXTRACTION, ExtractionFailureReason.TIMEOUT).imputed("0.1692").build();
        AttemptLog.append(file, first);
        AttemptLog.append(file, second);

        assertThat(AttemptLog.read(file).attempts()).containsExactly(first, second);
        assertThat(AttemptLog.read(file).warnings()).isEmpty();
    }

    // Spec: model-evaluation / Requirement: Registro de intentos y reanudación / Scenario: Última línea cortada
    @Test
    void ultimaLineaCortada(@TempDir Path run) throws Exception {
        Path file = run.resolve(AttemptLog.FILE);
        for (String id : List.of("inv-01", "inv-02", "dn-01")) {
            AttemptLog.append(file, attempt(id, "claude-haiku-5-5"));
        }
        Files.writeString(file, "{\"docId\":\"dn-0", StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.APPEND);

        AttemptLog.ReadResult result = AttemptLog.read(file);

        assertThat(result.attempts()).hasSize(3).allMatch(Attempt::isFinal);
        assertThat(result.warnings()).hasSize(1);
        assertThat(result.warnings().getFirst()).contains("última línea");
    }

    @Test
    void lineaDanadaEnMedioSeRechaza(@TempDir Path out) throws Exception {
        Path run = Files.createDirectories(out.resolve("r0"));
        Path file = run.resolve(AttemptLog.FILE);
        AttemptLog.append(file, attempt("inv-01", "claude-haiku-5-5"));
        Files.writeString(file, "no es json\n", StandardOpenOption.APPEND);
        AttemptLog.append(file, attempt("inv-02", "claude-haiku-5-5"));

        assertThatThrownBy(() -> AttemptLog.read(file)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("r0").hasMessageContaining("línea 2");
        assertThatThrownBy(() -> AttemptLog.totalSpent(out)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("r0");
    }

    @Test
    void repararElFinalQuitaLaLineaCortada(@TempDir Path run) throws Exception {
        Path file = run.resolve(AttemptLog.FILE);
        AttemptLog.append(file, attempt("inv-01", "claude-haiku-5-5"));
        Files.writeString(file, "{\"docId\":\"dn-0", StandardOpenOption.APPEND);

        AttemptLog.repairTail(file);
        AttemptLog.append(file, attempt("inv-02", "claude-haiku-5-5"));

        AttemptLog.ReadResult result = AttemptLog.read(file);
        assertThat(result.attempts()).extracting(Attempt::docId).containsExactly("inv-01", "inv-02");
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void gastoAcumuladoDeTodasLasEjecuciones(@TempDir Path out) throws Exception {
        AttemptLog.append(Files.createDirectories(out.resolve("r0")).resolve(AttemptLog.FILE),
                TestAttempts.of("inv-01", "m").cost("0.50").imputed("0.25").build());
        AttemptLog.append(Files.createDirectories(out.resolve("r1")).resolve(AttemptLog.FILE),
                TestAttempts.of("inv-01", "m").cost("1.00").build());

        assertThat(AttemptLog.totalSpent(out)).isEqualByComparingTo("1.75");
        assertThat(AttemptLog.totalSpent(out.resolve("no-existe"))).isEqualByComparingTo("0");
    }

    // Spec: model-evaluation / Requirement: Coste imputado a llamadas sin metadatos / Scenario: Tiempo agotado sin metadatos con el peor caso imputado
    @Test
    void tiempoAgotadoSinMetadatosConElPeorCasoImputado(@TempDir Path out) throws Exception {
        ExtractionMetadata classification = new ExtractionMetadata("anthropic", "claude-haiku-5-5",
                "classification/v1", 1100, 100, 900, new BigDecimal("0.00016"));
        PipelineResult.Failed failed = new PipelineResult.Failed(PipelineStage.EXTRACTION,
                ExtractionFailureReason.TIMEOUT, "tiempo agotado",
                new LlmUsage(List.of(new LlmCall(PipelineStage.CLASSIFICATION, classification))));
        WorstCase worst = CostEstimate.worstCase(1200, CostEstimateTest.SONNET, CostEstimateTest.HAIKU, 16_000);
        Attempt attempt = Attempt.from(failed,
                new Attempt.Context("inv-01", "claude-sonnet-5-5", Phase.FULL, TestAttempts.AT, worst), null);
        AttemptLog.append(Files.createDirectories(out.resolve("r1")).resolve(AttemptLog.FILE), attempt);

        assertThat(attempt.isFinal()).isFalse();
        assertThat(attempt.imputedCostUsd()).isEqualByComparingTo("0.1692");
        assertThat(AttemptLog.totalSpent(out)).isEqualByComparingTo("0.16936");
    }

    private static Attempt failedWithoutMetadata(ExtractionFailureReason reason) {
        ExtractionMetadata classification = new ExtractionMetadata("anthropic", "claude-haiku-5-5",
                "classification/v1", 1100, 100, 900, new BigDecimal("0.00016"));
        PipelineResult.Failed failed = new PipelineResult.Failed(PipelineStage.EXTRACTION, reason, "fallo",
                new LlmUsage(List.of(new LlmCall(PipelineStage.CLASSIFICATION, classification))));
        WorstCase worst = CostEstimate.worstCase(1200, CostEstimateTest.SONNET, CostEstimateTest.HAIKU, 16_000);
        return Attempt.from(failed,
                new Attempt.Context("inv-01", "claude-sonnet-5-5", Phase.FULL, TestAttempts.AT, worst), null);
    }

    // Spec: model-evaluation / Requirement: Coste imputado a llamadas sin metadatos / Scenario: Respuesta ilegible sin metadatos con el peor caso imputado
    @Test
    void respuestaIlegibleSinMetadatosConElPeorCasoImputado(@TempDir Path out) throws Exception {
        Attempt attempt = failedWithoutMetadata(ExtractionFailureReason.INVALID_RESPONSE);
        AttemptLog.append(Files.createDirectories(out.resolve("r1")).resolve(AttemptLog.FILE), attempt);

        assertThat(attempt.imputedCostUsd()).isEqualByComparingTo("0.1692");
        assertThat(AttemptLog.totalSpent(out)).isEqualByComparingTo("0.16936");
    }

    // Spec: model-evaluation / Requirement: Coste imputado a llamadas sin metadatos / Scenario: Límite de peticiones sin coste imputado
    @Test
    void limiteDePeticionesSinCosteImputado(@TempDir Path out) throws Exception {
        Attempt attempt = failedWithoutMetadata(ExtractionFailureReason.RATE_LIMITED);
        AttemptLog.append(Files.createDirectories(out.resolve("r1")).resolve(AttemptLog.FILE), attempt);

        assertThat(attempt.imputedCostUsd()).isEqualByComparingTo("0");
        assertThat(AttemptLog.totalSpent(out)).isEqualByComparingTo("0.00016");
    }

    @Test
    void otrosMotivosNoImputanNada() {
        WorstCase worst = new WorstCase(new BigDecimal("0.01"), new BigDecimal("0.30"));
        for (ExtractionFailureReason reason : List.of(ExtractionFailureReason.RATE_LIMITED,
                ExtractionFailureReason.AUTHENTICATION_FAILED, ExtractionFailureReason.NOT_CONFIGURED,
                ExtractionFailureReason.REQUEST_REJECTED)) {
            PipelineResult.Failed failed = new PipelineResult.Failed(PipelineStage.CLASSIFICATION, reason, "fallo",
                    LlmUsage.none());
            assertThat(Attempt.imputed(failed, worst)).as(reason.name()).isEqualByComparingTo("0");
        }
        for (ExtractionFailureReason reason : List.of(ExtractionFailureReason.PROVIDER_UNAVAILABLE,
                ExtractionFailureReason.TIMEOUT, ExtractionFailureReason.TRUNCATED, ExtractionFailureReason.REFUSED,
                ExtractionFailureReason.EMPTY_RESPONSE, ExtractionFailureReason.INVALID_RESPONSE)) {
            PipelineResult.Failed charged = new PipelineResult.Failed(PipelineStage.CLASSIFICATION, reason, "fallo",
                    LlmUsage.none());
            assertThat(Attempt.imputed(charged, worst)).as(reason.name()).isEqualByComparingTo("0.01");
        }
    }

    private static final class StandardOpenOption {
        static final java.nio.file.StandardOpenOption APPEND = java.nio.file.StandardOpenOption.APPEND;
    }
}
