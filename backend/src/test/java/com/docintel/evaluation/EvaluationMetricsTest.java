package com.docintel.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.document.DocumentStatus;
import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineStage;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionResult;
import com.docintel.validation.FindingCode;
import com.docintel.validation.ValidationDecision;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Métricas por modelo, conjuntos comunes y conclusión automática. */
class EvaluationMetricsTest {

    static final String HAIKU = "claude-haiku-5-5";
    static final String SONNET = "claude-sonnet-5-5";
    static final String OPUS = "claude-opus-5-5";
    static final List<String> MODELS = List.of(HAIKU, SONNET, OPUS);

    private static DatasetDocument document(DatasetLabel label) {
        return new DatasetDocument(label, false, Path.of(label.id() + ".pdf"));
    }

    private static DatasetDocument document(String id) {
        return document(RepoLabels.label(id));
    }

    private static DatasetDocument withExtraction(String id, ExtractionResult extraction) {
        DatasetLabel l = RepoLabels.label(id);
        return document(new DatasetLabel(l.id(), l.expectedType(), l.pageCount(), l.scanned(), l.layout(), l.tags(),
                l.expectedDecision(), l.expectedFindings(), Optional.of(extraction)));
    }

    /** Métricas de un modelo con todos los documentos dados en los dos conjuntos. */
    private static ModelMetrics metrics(String model, List<DatasetDocument> documents, List<Attempt> attempts,
            List<EvaluationMetrics.FieldFailure> failures) {
        Map<String, Map<String, Attempt>> finals = new LinkedHashMap<>();
        for (Attempt attempt : attempts) {
            finals.computeIfAbsent(attempt.docId(), id -> new LinkedHashMap<>()).put(attempt.model(), attempt);
        }
        return EvaluationMetrics.modelMetrics(model, documents, documents, finals, attempts, failures);
    }

    private static ModelMetrics metrics(List<DatasetDocument> documents, List<Attempt> attempts) {
        return metrics(HAIKU, documents, attempts, new ArrayList<>());
    }

    private static Dataset dataset(String... ids) {
        List<DatasetDocument> documents = new ArrayList<>();
        for (String id : ids) {
            documents.add(document(id));
        }
        return new Dataset(new DatasetManifest("v1", 1L, List.of()), "0".repeat(64), documents);
    }

    private static Attempt perfect(String id, String model) {
        ExtractionResult extraction = RepoLabels.label(id).extraction().orElse(null);
        TestAttempts attempt = TestAttempts.of(id, model);
        if (extraction == null) {
            attempt.completed(PipelineOutcome.UNSUPPORTED, DocumentStatus.UNSUPPORTED, DocumentType.UNSUPPORTED);
        } else {
            attempt.extracted(extraction, ValidationDecision.VALID);
        }
        return attempt.build();
    }

    // Spec: model-evaluation / Requirement: Acierto por campo / Scenario: Acierto con un fallo de cada clase
    @Test
    void aciertoConUnFalloDeCadaClase() {
        ExtractionResult expected = Extractions.modify(RepoLabels.extraction("inv-02"), json -> {
            Extractions.set(json, "series", null);
            Extractions.set(json, "paymentMethod", null);
            Extractions.set(json, "total", "181.50");
            Extractions.set(json, "dueDate", "2026-04-01");
        });
        assertThat(FieldComparison.headerFields(expected).values().stream().filter(ExtractedField::isPresent))
                .hasSize(12);
        ExtractionResult actual = Extractions.modify(expected, json -> {
            Extractions.set(json, "total", "180.00");
            Extractions.set(json, "dueDate", null);
            Extractions.set(json, "series", "A");
        });
        List<EvaluationMetrics.FieldFailure> failures = new ArrayList<>();

        ModelMetrics metrics = metrics(HAIKU, List.of(withExtraction("inv-02", expected)),
                List.of(TestAttempts.of("inv-02", HAIKU).extracted(actual, ValidationDecision.VALID).build()),
                failures);

        assertThat(metrics.fields()).isEqualTo(new Ratio(14, 17));
        assertThat(metrics.fields().percent()).isEqualByComparingTo("82.4");
        assertThat(metrics.fieldsWithValue()).isEqualTo(new Ratio(10, 12));
        assertThat(metrics.fieldsWithValue().percent()).isEqualByComparingTo("83.3");
        assertThat(metrics.invented()).isEqualTo(1);
        assertThat(metrics.failuresByPath()).containsOnly(
                Map.entry("total", Map.of(FieldResult.DISTINTO, 1)),
                Map.entry("dueDate", Map.of(FieldResult.OMITIDO, 1)),
                Map.entry("series", Map.of(FieldResult.INVENTADO, 1)));
        assertThat(failures).extracting(EvaluationMetrics.FieldFailure::path)
                .containsExactlyInAnyOrder("total", "dueDate", "series");
    }

    // Spec: model-evaluation / Requirement: Acierto de líneas y del desglose de IVA / Scenario: Línea distinta y línea de más
    @Test
    void lineaDistintaYLineaDeMas() {
        ExtractionResult expected = RepoLabels.extraction("inv-02");
        ExtractionResult actual = Extractions.modify(expected, json -> {
            ArrayNode lines = Extractions.array(json, "lines");
            assertThat(lines).hasSize(4);
            lines.add(lines.get(0).deepCopy());
            Extractions.set(json, "lines[3].quantity",
                    new BigDecimal(Extractions.node(json, "lines[3].quantity.value").stringValue())
                            .subtract(BigDecimal.ONE).toPlainString());
        });

        ModelMetrics metrics = metrics(List.of(document("inv-02")),
                List.of(TestAttempts.of("inv-02", HAIKU).extracted(actual, ValidationDecision.VALID).build()));

        assertThat(metrics.lines()).isEqualTo(new Ratio(3, 5));
        assertThat(metrics.lines().percent()).isEqualByComparingTo("60.0");
        assertThat(metrics.exactLineCount()).isEqualTo(new Ratio(0, 1));
    }

    private static void tax(ObjectNode json, String... values) {
        ArrayNode taxes = Extractions.array(json, "taxBreakdown");
        ObjectNode template = (ObjectNode) taxes.get(0).deepCopy();
        taxes.removeAll();
        for (int i = 0; i < values.length; i += 3) {
            ObjectNode entry = template.deepCopy();
            taxes.add(entry);
            Extractions.set(json, "taxBreakdown[" + i / 3 + "].base", values[i]);
            Extractions.set(json, "taxBreakdown[" + i / 3 + "].rate", values[i + 1]);
            Extractions.set(json, "taxBreakdown[" + i / 3 + "].amount", values[i + 2]);
        }
    }

    // Spec: model-evaluation / Requirement: Acierto de líneas y del desglose de IVA / Scenario: Desglose de IVA correcto
    @Test
    void desgloseDeIvaCorrecto() {
        ExtractionResult expected = Extractions.modify(RepoLabels.extraction("inv-02"),
                json -> tax(json, "100.00", "21", "21.00", "50.00", "10", "5.00"));
        ExtractionResult actual = Extractions.modify(expected,
                json -> tax(json, "100.0", "21.00", "21", "50", "10", "5.0"));

        ModelMetrics metrics = metrics(List.of(withExtraction("inv-02", expected)),
                List.of(TestAttempts.of("inv-02", HAIKU).extracted(actual, ValidationDecision.VALID).build()));

        assertThat(metrics.taxBreakdown()).isEqualTo(new Ratio(2, 2));
        assertThat(metrics.taxBreakdown().percent()).isEqualByComparingTo("100.0");
    }

    // Spec: model-evaluation / Requirement: Acierto de la clasificación / Scenario: Ambigua y fallida cuentan como error
    @Test
    void ambiguaYFallidaCuentanComoError() {
        List<Attempt> attempts = List.of(perfect("inv-02", HAIKU),
                TestAttempts.of("dn-01", HAIKU).completed(PipelineOutcome.AMBIGUOUS, DocumentStatus.NEEDS_REVIEW,
                        DocumentType.INVOICE, DocumentType.DELIVERY_NOTE).build(),
                TestAttempts.of("uns-01", HAIKU)
                        .failed(PipelineStage.CLASSIFICATION, ExtractionFailureReason.INVALID_RESPONSE).build());

        EvaluationMetrics.Result result = EvaluationMetrics.compute(dataset("inv-02", "dn-01", "uns-01"),
                List.of(HAIKU), attempts);

        assertThat(result.metrics().getFirst().classification()).isEqualTo(new Ratio(1, 3));
        assertThat(result.metrics().getFirst().classification().percent()).isEqualByComparingTo("33.3");
    }

    /** Extracción con solo los primeros {@code n} campos de cabecera con valor y sin líneas ni desglose. */
    private static ExtractionResult onlyHeader(ExtractionResult base, int n) {
        return Extractions.modify(base, json -> {
            int kept = 0;
            for (var entry : FieldComparison.headerFields(base).entrySet()) {
                if (entry.getValue().isPresent() && kept < n) {
                    kept++;
                } else {
                    Extractions.set(json, entry.getKey(), null);
                }
            }
            Extractions.array(json, "lines").removeAll();
            Extractions.array(json, "taxBreakdown").removeAll();
        });
    }

    // Spec: model-evaluation / Requirement: Citas sin respaldo / Scenario: Dos citas sin respaldo
    @Test
    void dosCitasSinRespaldo() {
        ExtractionResult first = RepoLabels.extraction("inv-02");
        int firstCount = FieldComparison.presentLeafCount(first);
        ExtractionResult second = onlyHeader(RepoLabels.extraction("inv-01"), 40 - firstCount);
        assertThat(firstCount + FieldComparison.presentLeafCount(second)).isEqualTo(40);

        ModelMetrics metrics = metrics(List.of(document("inv-02"), document("inv-01")), List.of(
                TestAttempts.of("inv-02", HAIKU).extracted(first, ValidationDecision.NEEDS_REVIEW,
                        new ExpectedFinding(FindingCode.SIN_RESPALDO, "total")).build(),
                TestAttempts.of("inv-01", HAIKU).extracted(second, ValidationDecision.NEEDS_REVIEW,
                        new ExpectedFinding(FindingCode.SIN_RESPALDO, "number")).build()));

        assertThat(metrics.unsupportedQuotes()).isEqualTo(new Ratio(2, 40));
        assertThat(metrics.unsupportedQuotes().percent()).isEqualByComparingTo("5.0");
    }

    // Spec: model-evaluation / Requirement: Citas sin respaldo / Scenario: Sin extracciones
    @Test
    void sinExtracciones() {
        ModelMetrics metrics = metrics(List.of(document("uns-01")), List.of(perfect("uns-01", HAIKU)));

        assertThat(metrics.unsupportedQuotes().percent()).isNull();
        assertThat(ReportWriter.percent(metrics.unsupportedQuotes())).isEqualTo("—");
    }

    // Spec: model-evaluation / Requirement: Citas sin respaldo / Scenario: Retención contada una vez
    @Test
    void retencionContadaUnaVez() {
        ExtractionResult base = Extractions.modify(RepoLabels.extraction("inv-01"), json -> {
            Extractions.set(json, "withholding.base", "100.00");
            Extractions.set(json, "withholding.rate", "15");
            Extractions.set(json, "withholding.amount", "15.00");
        });
        ExtractionResult extraction = Extractions.modify(base, json -> {
            int kept = 0;
            for (var entry : FieldComparison.headerFields(base).entrySet()) {
                boolean withholding = entry.getKey().startsWith("withholding.");
                if (!entry.getValue().isPresent()) {
                    continue;
                }
                if (withholding || kept < 7) {
                    kept += withholding ? 0 : 1;
                } else {
                    Extractions.set(json, entry.getKey(), null);
                }
            }
        });
        assertThat(FieldComparison.headerFields(extraction).values().stream().filter(ExtractedField::isPresent))
                .hasSize(10);

        ModelMetrics metrics = metrics(List.of(document("inv-01")), List.of(TestAttempts.of("inv-01", HAIKU)
                .extracted(extraction, ValidationDecision.NEEDS_REVIEW,
                        new ExpectedFinding(FindingCode.SIN_RESPALDO, "withholding.amount")).build()));

        assertThat(metrics.unsupportedQuotes()).isEqualTo(new Ratio(1, 21));
        assertThat(metrics.unsupportedQuotes().percent()).isEqualByComparingTo("4.8");
    }

    // Spec: model-evaluation / Requirement: Acuerdo con la decisión esperada y errores sembrados / Scenario: Acuerdo con un desacuerdo y un fallo
    @Test
    void acuerdoConUnDesacuerdoYUnFallo() {
        List<Attempt> attempts = List.of(
                perfect("inv-01", HAIKU),
                TestAttempts.of("inv-02", HAIKU).extracted(RepoLabels.extraction("inv-02"),
                        ValidationDecision.NEEDS_REVIEW, new ExpectedFinding(FindingCode.SIN_RESPALDO, "total"))
                        .build(),
                TestAttempts.of("inv-12", HAIKU).extracted(RepoLabels.extraction("inv-12"),
                        ValidationDecision.NEEDS_REVIEW,
                        new ExpectedFinding(FindingCode.NIF_INVALIDO, "issuer.taxId")).build(),
                TestAttempts.of("inv-03", HAIKU).failed(PipelineStage.EXTRACTION, ExtractionFailureReason.TRUNCATED)
                        .extractionType(DocumentType.INVOICE).build());

        EvaluationMetrics.Result result = EvaluationMetrics.compute(dataset("inv-01", "inv-02", "inv-12", "inv-03"),
                List.of(HAIKU), attempts);

        assertThat(result.commonExtractionSet()).containsExactly("inv-01", "inv-02", "inv-12", "inv-03");
        assertThat(result.metrics().getFirst().decisionAgreement()).isEqualTo(new Ratio(2, 4));
        assertThat(result.metrics().getFirst().decisionAgreement().percent()).isEqualByComparingTo("50.0");
    }

    // Spec: model-evaluation / Requirement: Acuerdo con la decisión esperada y errores sembrados / Scenario: Ambigua frente a revisión esperada
    @Test
    void ambiguaFrenteARevisionEsperada() {
        Attempt ambiguous = TestAttempts.of("inv-12", HAIKU).completed(PipelineOutcome.AMBIGUOUS,
                DocumentStatus.NEEDS_REVIEW, DocumentType.INVOICE, DocumentType.DELIVERY_NOTE).build();
        Attempt noText = TestAttempts.of("inv-12", SONNET).completed(PipelineOutcome.NO_TEXT,
                DocumentStatus.NEEDS_REVIEW).build();

        assertThat(EvaluationMetrics.observedStatus(ambiguous)).isEqualTo("AMBIGUOUS");
        assertThat(EvaluationMetrics.observedStatus(noText)).isEqualTo("NO_TEXT");
        assertThat(metrics(HAIKU, List.of(document("inv-12")), List.of(ambiguous), new ArrayList<>())
                .decisionAgreement()).isEqualTo(new Ratio(0, 1));
        assertThat(metrics(SONNET, List.of(document("inv-12")), List.of(noText), new ArrayList<>())
                .decisionAgreement()).isEqualTo(new Ratio(0, 1));
    }

    // Spec: model-evaluation / Requirement: Acuerdo con la decisión esperada y errores sembrados / Scenario: Error sembrado detectado
    @Test
    void errorSembradoDetectado() {
        Attempt attempt = TestAttempts.of("inv-12", HAIKU).extracted(RepoLabels.extraction("inv-12"),
                ValidationDecision.NEEDS_REVIEW, new ExpectedFinding(FindingCode.NIF_INVALIDO, "issuer.taxId"),
                new ExpectedFinding(FindingCode.SIN_RESPALDO, "total")).build();

        ModelMetrics metrics = metrics(List.of(document("inv-12")), List.of(attempt));

        assertThat(metrics.seededErrors()).isEqualTo(new Ratio(1, 1));
        assertThat(metrics.seededErrors().percent()).isEqualByComparingTo("100.0");
    }

    // Spec: model-evaluation / Requirement: Latencia y tokens / Scenario: Media y p90
    @Test
    void mediaYP90() {
        List<Long> latencies = List.of(1000L, 2000L, 3000L, 4000L, 5000L, 6000L, 7000L, 8000L, 9000L, 10000L);
        assertThat(EvaluationMetrics.meanMillis(latencies)).isEqualTo(5500L);
        assertThat(EvaluationMetrics.p90Millis(latencies)).isEqualTo(9000L);
    }

    // Spec: model-evaluation / Requirement: Latencia y tokens / Scenario: Media con redondeo y un solo valor
    @Test
    void mediaConRedondeoYUnSoloValor() {
        assertThat(EvaluationMetrics.meanMillis(List.of(1000L, 1001L))).isEqualTo(1001L);
        assertThat(EvaluationMetrics.p90Millis(List.of(1000L, 1001L))).isEqualTo(1001L);
        assertThat(EvaluationMetrics.meanMillis(List.of(1234L))).isEqualTo(1234L);
        assertThat(EvaluationMetrics.p90Millis(List.of(1234L))).isEqualTo(1234L);
        assertThat(EvaluationMetrics.meanMillis(List.of())).isNull();
        assertThat(EvaluationMetrics.p90Millis(List.of())).isNull();
    }

    /** Intentos del escenario «Documento mal clasificado solo por un modelo», con llamadas de prueba. */
    static List<Attempt> misclassifiedByHaiku() {
        List<Attempt> attempts = new ArrayList<>();
        for (String model : MODELS) {
            for (String id : List.of("inv-02", "dn-01", "uns-01")) {
                TestAttempts attempt = TestAttempts.of(id, model)
                        .call(PipelineStage.CLASSIFICATION, HAIKU, 1100, 100, 900, "0.00016");
                ExtractionResult expected = RepoLabels.label(id).extraction().orElse(null);
                if (model.equals(HAIKU) && id.equals("dn-01")) {
                    attempt.extracted(RepoLabels.extraction("inv-02"), ValidationDecision.NEEDS_REVIEW,
                            new ExpectedFinding(FindingCode.SIN_RESPALDO, "number"));
                    attempt.call(PipelineStage.EXTRACTION, model, 50_000, 5_000, 99_000, "0.01");
                } else if (expected == null) {
                    attempt.completed(PipelineOutcome.UNSUPPORTED, DocumentStatus.UNSUPPORTED,
                            DocumentType.UNSUPPORTED);
                } else {
                    attempt.extracted(expected, ValidationDecision.VALID);
                    attempt.call(PipelineStage.EXTRACTION, model, 3000, 1200,
                            id.equals("inv-02") ? 2000 : 77_000, "0.01");
                }
                attempts.add(attempt.build());
            }
        }
        return attempts;
    }

    // Spec: model-evaluation / Requirement: Conjunto común de comparación / Scenario: Documento mal clasificado solo por un modelo
    @Test
    void documentoMalClasificadoSoloPorUnModelo() {
        EvaluationMetrics.Result result = EvaluationMetrics.compute(dataset("inv-02", "dn-01", "uns-01"), MODELS,
                misclassifiedByHaiku());

        assertThat(result.commonSet()).containsExactly("inv-02", "dn-01", "uns-01");
        assertThat(result.commonExtractionSet()).containsExactly("inv-02", "uns-01");
        for (ModelMetrics metrics : result.metrics()) {
            assertThat(metrics.fields()).as(metrics.model()).isEqualTo(new Ratio(17, 17));
            assertThat(metrics.lines()).as(metrics.model()).isEqualTo(new Ratio(4, 4));
            assertThat(metrics.unsupportedQuotes().numerator()).as(metrics.model()).isZero();
            assertThat(metrics.decisionAgreement()).as(metrics.model()).isEqualTo(new Ratio(2, 2));
        }
        assertThat(result.metrics().get(0).classification().percent()).isEqualByComparingTo("66.7");
        assertThat(result.metrics().get(1).classification().percent()).isEqualByComparingTo("100.0");
        assertThat(result.metrics().get(2).classification().percent()).isEqualByComparingTo("100.0");
    }

    // Spec: model-evaluation / Requirement: Latencia y tokens / Scenario: Latencia y tokens del conjunto común de extracción
    @Test
    void latenciaYTokensDelConjuntoComunDeExtraccion() {
        EvaluationMetrics.Result result = EvaluationMetrics.compute(dataset("inv-02", "dn-01", "uns-01"), MODELS,
                misclassifiedByHaiku());

        for (ModelMetrics metrics : result.metrics()) {
            assertThat(metrics.latencyMeanMillis()).as(metrics.model()).isEqualTo(2000L);
            assertThat(metrics.latencyP90Millis()).as(metrics.model()).isEqualTo(2000L);
            assertThat(metrics.extractionTokens().input()).as(metrics.model()).isEqualTo(3000L);
            assertThat(metrics.extractionTokens().output()).as(metrics.model()).isEqualTo(1200L);
            assertThat(metrics.extractionTokens().meanInputPerDocument()).isEqualByComparingTo("1500.0");
            assertThat(metrics.classificationTokens().input()).as(metrics.model()).isEqualTo(3300L);
            assertThat(metrics.classificationTokens().output()).as(metrics.model()).isEqualTo(300L);
        }
    }

    // Spec: model-evaluation / Requirement: Coste por modelo / Scenario: Coste total y por documento
    @Test
    void costeTotalYPorDocumento() {
        List<Attempt> attempts = List.of(
                TestAttempts.of("inv-01", HAIKU).extracted(RepoLabels.extraction("inv-01"), ValidationDecision.VALID)
                        .cost("0.03").build(),
                TestAttempts.of("inv-02", HAIKU).extracted(RepoLabels.extraction("inv-02"), ValidationDecision.VALID)
                        .cost("0.04").build(),
                TestAttempts.of("uns-01", HAIKU).completed(PipelineOutcome.UNSUPPORTED, DocumentStatus.UNSUPPORTED,
                        DocumentType.UNSUPPORTED).cost("0.05").build(),
                TestAttempts.of("dn-01", HAIKU).failed(PipelineStage.EXTRACTION, ExtractionFailureReason.RATE_LIMITED)
                        .cost("0.01").build());

        EvaluationMetrics.Result result = EvaluationMetrics.compute(dataset("inv-01", "inv-02", "uns-01", "dn-01"),
                List.of(HAIKU), attempts);

        assertThat(result.commonSet()).containsExactly("inv-01", "inv-02", "uns-01");
        assertThat(result.metrics().getFirst().totalCostUsd()).isEqualByComparingTo("0.13");
        assertThat(result.metrics().getFirst().costPerDocumentUsd()).isEqualByComparingTo("0.04");
    }

    private static ModelMetrics withAccuracy(String model, int correct, String costPerDocument) {
        Ratio zero = new Ratio(0, 0);
        ModelMetrics.Tokens tokens = new ModelMetrics.Tokens(0, 0, null, null);
        return new ModelMetrics(model, zero, new Ratio(correct, 200), zero, 0, Map.of(), zero, zero, zero, zero,
                zero, zero, null, null, tokens, tokens, BigDecimal.ZERO, new BigDecimal(costPerDocument));
    }

    // Spec: model-evaluation / Requirement: Conclusión automática / Scenario: Conclusión entre modelos cercanos
    @Test
    void conclusionEntreModelosCercanos() {
        List<ModelMetrics> metrics = List.of(withAccuracy(HAIKU, 160, "0.001"), withAccuracy(SONNET, 181, "0.02"),
                withAccuracy(OPUS, 182, "0.04"));
        assertThat(metrics).extracting(m -> m.fields().percent().toPlainString())
                .containsExactly("80.0", "90.5", "91.0");

        assertThat(EvaluationMetrics.conclusion(metrics)).contains(SONNET);
    }

    @Test
    void conclusionConEmpateDeCoste() {
        assertThat(EvaluationMetrics.conclusion(List.of(withAccuracy(HAIKU, 181, "0.02"),
                withAccuracy(SONNET, 182, "0.02"), withAccuracy(OPUS, 182, "0.02")))).contains(SONNET);
        assertThat(EvaluationMetrics.conclusion(List.of())).isEmpty();
    }
}
