package com.docintel.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentStatus;
import com.docintel.document.PipelineOutcome;
import com.docintel.extraction.DocumentType;
import com.docintel.validation.ValidationDecision;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Informe en Markdown y JSON a partir de las métricas. */
class ReportWriterTest {

    private static final List<String> MODELS = EvaluationMetricsTest.MODELS;

    private static Attempt perfect(DatasetDocument document, String model) {
        TestAttempts attempt = TestAttempts.of(document.id(), model).cost("0.01");
        if (document.label().extraction().isEmpty()) {
            attempt.completed(PipelineOutcome.UNSUPPORTED, DocumentStatus.UNSUPPORTED, DocumentType.UNSUPPORTED);
        } else {
            ValidationDecision decision = ValidationDecision.valueOf(document.label().expectedDecision().name());
            attempt.extracted(document.label().extraction().get(), decision,
                    document.label().expectedFindings().toArray(ExpectedFinding[]::new));
        }
        return attempt.build();
    }

    private static RunFingerprint fingerprint(Dataset dataset) {
        return new RunFingerprint("v1", dataset.manifestSha256(), MODELS, "claude-haiku-5-5", "anthropic", "low",
                16000, 0, 600, "v1", "v1", "0".repeat(64));
    }

    // Spec: model-evaluation / Requirement: Conjunto común de comparación / Scenario: Un modelo con un documento menos
    @Test
    void unModeloConUnDocumentoMenos(@TempDir Path run) throws Exception {
        Dataset dataset = DatasetReader.read(RepoLabels.DATASET);
        List<Attempt> attempts = new ArrayList<>();
        for (DatasetDocument document : dataset.documents()) {
            for (String model : MODELS) {
                if (!(model.equals("claude-opus-5-5") && document.id().equals("dn-08"))) {
                    attempts.add(perfect(document, model));
                }
            }
        }

        EvaluationMetrics.Result result = EvaluationMetrics.compute(dataset, MODELS, attempts);
        ReportWriter.write(run, new ReportWriter.Report("r1", fingerprint(dataset), new BigDecimal("4.00"),
                new BigDecimal("0.77"), new BigDecimal("0.77"), result));

        assertThat(result.commonSet()).hasSize(25).doesNotContain("dn-08");
        assertThat(result.commonExtractionSet()).hasSize(25);
        for (ModelMetrics metrics : result.metrics()) {
            assertThat(metrics.classification().denominator()).isEqualTo(25);
            assertThat(metrics.decisionAgreement()).isEqualTo(new Ratio(25, 25));
            assertThat(metrics.fields().percent()).isEqualByComparingTo("100.0");
        }
        String markdown = Files.readString(run.resolve(ReportWriter.MARKDOWN));
        assertThat(markdown).contains("Conjunto común: 25 de 26 documentos")
                .contains("Conjunto común de extracción: 25 de 26 documentos");
        var json = Json.parse(Files.readString(run.resolve(ReportWriter.JSON)));
        assertThat(json.get("commonSet").get("count").asInt()).isEqualTo(25);
        assertThat(json.get("datasetSize").asInt()).isEqualTo(26);
    }

    @Test
    void elInformeEsDeterministaYNoTieneRutasNiMarcasDeTiempo(@TempDir Path first, @TempDir Path second)
            throws Exception {
        Dataset dataset = DatasetReader.read(RepoLabels.DATASET);
        List<Attempt> attempts = EvaluationMetricsTest.misclassifiedByHaiku();
        ReportWriter.Report report = new ReportWriter.Report("r1", fingerprint(dataset), new BigDecimal("4.00"),
                new BigDecimal("0.1"), new BigDecimal("0.1"), EvaluationMetrics.compute(dataset, MODELS, attempts));

        ReportWriter.write(first, report);
        ReportWriter.write(second, report);

        for (String file : List.of(ReportWriter.JSON, ReportWriter.MARKDOWN)) {
            String content = Files.readString(first.resolve(file));
            assertThat(content).isEqualTo(Files.readString(second.resolve(file)));
            assertThat(content).doesNotContain(first.toString()).doesNotContain("2026-12-10T");
        }
        String markdown = Files.readString(first.resolve(ReportWriter.MARKDOWN));
        assertThat(markdown).contains("| claude-haiku-5-5 |").contains("| claude-sonnet-5-5 |")
                .contains("| claude-opus-5-5 |").contains("Mejor relación calidad/coste");
    }
}
