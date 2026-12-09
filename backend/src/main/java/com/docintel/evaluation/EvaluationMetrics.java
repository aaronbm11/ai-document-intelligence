package com.docintel.evaluation;

import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineStage;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionResult;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * Métricas de una ejecución a partir de las etiquetas y los intentos (decisión 10 del diseño). Cada pipeline vuelve a
 * clasificar, así que las métricas de calidad usan el conjunto común de extracción (documentos con intento definitivo
 * para todos los modelos y bien clasificados por todos).
 */
public final class EvaluationMetrics {

    /** Puntos de acierto global por campo dentro de los que un modelo compite por la mejor relación calidad/coste. */
    static final BigDecimal CONCLUSION_MARGIN = new BigDecimal("2.0");

    /**
     * Fallo de un campo de un documento con un modelo.
     *
     * @param expected valor esperado como texto, o {@code null}
     * @param actual valor extraído como texto, o {@code null}
     */
    public record FieldFailure(String docId, String model, String path, FieldResult result, String expected,
            String actual) {}

    /** Resultado de un documento con un modelo. */
    public record DocumentModelDetail(String model, boolean hasFinalAttempt, boolean classifiedCorrectly,
            String observed, Map<FieldResult, Integer> fieldCounts) {}

    /** Detalle de un documento: tipo y decisión esperados, si está en cada conjunto y el resultado de cada modelo. */
    public record DocumentDetail(String docId, DocumentType expectedType, ExpectedDecision expectedDecision,
            boolean inCommonSet, boolean inCommonExtractionSet, List<DocumentModelDetail> models) {}

    /**
     * Resultado completo.
     *
     * @param conclusion modelo con la mejor relación calidad/coste, o vacío si no hay aciertos que comparar
     */
    public record Result(List<String> models, int datasetSize, List<String> commonSet,
            List<String> commonExtractionSet, List<ModelMetrics> metrics, Optional<String> conclusion,
            List<FieldFailure> failures, List<DocumentDetail> documents) {}

    private EvaluationMetrics() {}

    /** Calcula las métricas. Si un par tiene varios intentos definitivos, cuenta el último. */
    public static Result compute(Dataset dataset, List<String> models, List<Attempt> attempts) {
        Map<String, Map<String, Attempt>> finals = new LinkedHashMap<>();
        for (Attempt attempt : attempts) {
            if (attempt.isFinal()) {
                finals.computeIfAbsent(attempt.docId(), id -> new LinkedHashMap<>()).put(attempt.model(), attempt);
            }
        }
        List<DatasetDocument> common = new ArrayList<>();
        List<DatasetDocument> commonExtraction = new ArrayList<>();
        for (DatasetDocument document : dataset.documents()) {
            Map<String, Attempt> byModel = finals.getOrDefault(document.id(), Map.of());
            if (models.stream().allMatch(byModel::containsKey)) {
                common.add(document);
                if (models.stream().allMatch(model -> classifiedCorrectly(document.label(), byModel.get(model)))) {
                    commonExtraction.add(document);
                }
            }
        }

        List<ModelMetrics> metrics = new ArrayList<>();
        List<FieldFailure> failures = new ArrayList<>();
        for (String model : models) {
            metrics.add(modelMetrics(model, common, commonExtraction, finals, attempts, failures));
        }

        List<DocumentDetail> details = new ArrayList<>();
        for (DatasetDocument document : dataset.documents()) {
            List<DocumentModelDetail> perModel = new ArrayList<>();
            for (String model : models) {
                Attempt attempt = finals.getOrDefault(document.id(), Map.of()).get(model);
                Map<FieldResult, Integer> counts = new EnumMap<>(FieldResult.class);
                if (attempt != null && document.label().extraction().isPresent()) {
                    FieldComparison.compareHeader(document.label().extraction().get(), extractionOf(attempt))
                            .values().forEach(result -> counts.merge(result, 1, Integer::sum));
                }
                perModel.add(new DocumentModelDetail(model, attempt != null,
                        attempt != null && classifiedCorrectly(document.label(), attempt),
                        attempt == null ? null : observedStatus(attempt), counts));
            }
            details.add(new DocumentDetail(document.id(), document.label().expectedType(),
                    document.label().expectedDecision(), common.contains(document),
                    commonExtraction.contains(document), perModel));
        }

        return new Result(List.copyOf(models), dataset.documents().size(),
                common.stream().map(DatasetDocument::id).toList(),
                commonExtraction.stream().map(DatasetDocument::id).toList(), metrics, conclusion(metrics), failures,
                details);
    }

    /**
     * Métricas de un modelo sobre un conjunto común y un conjunto común de extracción dados; {@code finals} da el
     * intento definitivo de cada documento por modelo. Los fallos de campos se añaden a {@code failures}.
     */
    static ModelMetrics modelMetrics(String model, List<DatasetDocument> common,
            List<DatasetDocument> commonExtraction, Map<String, Map<String, Attempt>> finals,
            List<Attempt> attempts, List<FieldFailure> failures) {
        int classificationCorrect = 0;
        long classificationInput = 0;
        long classificationOutput = 0;
        BigDecimal commonCost = BigDecimal.ZERO;
        for (DatasetDocument document : common) {
            Attempt attempt = finals.get(document.id()).get(model);
            if (classifiedCorrectly(document.label(), attempt)) {
                classificationCorrect++;
            }
            for (Attempt.CallInfo call : attempt.calls(PipelineStage.CLASSIFICATION)) {
                classificationInput += call.inputTokens();
                classificationOutput += call.outputTokens();
            }
            commonCost = commonCost.add(attempt.cost());
        }

        int fieldsCorrect = 0;
        int fieldsTotal = 0;
        int withValueCorrect = 0;
        int withValue = 0;
        int invented = 0;
        Map<String, Map<FieldResult, Integer>> failuresByPath = new TreeMap<>();
        int linesCorrect = 0;
        int linesDenominator = 0;
        int exactLines = 0;
        int lineDocuments = 0;
        int taxCorrect = 0;
        int taxDenominator = 0;
        int unsupported = 0;
        int presentLeaves = 0;
        int agreements = 0;
        int seededExpected = 0;
        int seededDetected = 0;
        List<Long> latencies = new ArrayList<>();
        long extractionInput = 0;
        long extractionOutput = 0;
        for (DatasetDocument document : commonExtraction) {
            DatasetLabel label = document.label();
            Attempt attempt = finals.get(document.id()).get(model);
            ExtractionResult actual = extractionOf(attempt);
            if (label.extraction().isPresent()) {
                ExtractionResult expected = label.extraction().get();
                SequencedMap<String, FieldResult> results = FieldComparison.compareHeader(expected, actual);
                var expectedFields = FieldComparison.headerFields(expected);
                var actualFields = actual == null || actual.type() != expected.type() ? null
                        : FieldComparison.headerFields(actual);
                for (Map.Entry<String, FieldResult> entry : results.entrySet()) {
                    String path = entry.getKey();
                    FieldResult result = entry.getValue();
                    boolean hasValue = expectedFields.get(path).isPresent();
                    fieldsTotal++;
                    if (hasValue) {
                        withValue++;
                    }
                    if (result == FieldResult.CORRECTO) {
                        fieldsCorrect++;
                        if (hasValue) {
                            withValueCorrect++;
                        }
                        continue;
                    }
                    if (result == FieldResult.INVENTADO) {
                        invented++;
                    }
                    failuresByPath.computeIfAbsent(path, p -> new EnumMap<>(FieldResult.class))
                            .merge(result, 1, Integer::sum);
                    failures.add(new FieldFailure(document.id(), model, path, result,
                            text(expectedFields.get(path).value()),
                            actualFields == null ? null : text(actualFields.get(path).value())));
                }
                FieldComparison.ListComparison lines = FieldComparison.compareLines(expected, actual);
                linesCorrect += lines.correct();
                linesDenominator += lines.denominator();
                lineDocuments++;
                if (actual != null && actual.type() == expected.type() && lines.exactCount()) {
                    exactLines++;
                }
                FieldComparison.ListComparison taxes = FieldComparison.compareTaxBreakdown(expected, actual);
                taxCorrect += taxes.correct();
                taxDenominator += taxes.denominator();
            }
            if (attempt.kind() == Attempt.Kind.COMPLETED && attempt.outcome() == PipelineOutcome.EXTRACTED
                    && attempt.extraction() != null) {
                presentLeaves += FieldComparison.presentLeafCount(attempt.extraction());
                unsupported += (int) attempt.findings().stream()
                        .filter(finding -> finding.code() == FindingCode.SIN_RESPALDO).count();
            }
            if (observedStatus(attempt).equals(label.expectedDecision().name())) {
                agreements++;
            }
            for (ExpectedFinding expected : label.expectedFindings()) {
                seededExpected++;
                if (attempt.validationDecision() != null && attempt.findings().contains(expected)) {
                    seededDetected++;
                }
            }
            for (Attempt.CallInfo call : attempt.calls(PipelineStage.EXTRACTION)) {
                latencies.add(call.latencyMillis());
                extractionInput += call.inputTokens();
                extractionOutput += call.outputTokens();
            }
        }

        BigDecimal totalCost = attempts.stream().filter(a -> a.model().equals(model)).map(Attempt::cost)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal costPerDocument = common.isEmpty() ? null
                : commonCost.divide(BigDecimal.valueOf(common.size()), MathContext.DECIMAL128);
        return new ModelMetrics(model, new Ratio(classificationCorrect, common.size()),
                new Ratio(fieldsCorrect, fieldsTotal), new Ratio(withValueCorrect, withValue), invented,
                failuresByPath, new Ratio(linesCorrect, linesDenominator), new Ratio(exactLines, lineDocuments),
                new Ratio(taxCorrect, taxDenominator), new Ratio(unsupported, presentLeaves),
                new Ratio(agreements, commonExtraction.size()), new Ratio(seededDetected, seededExpected),
                meanMillis(latencies), p90Millis(latencies),
                tokens(extractionInput, extractionOutput, commonExtraction.size()),
                tokens(classificationInput, classificationOutput, common.size()), totalCost, costPerDocument);
    }

    /**
     * Un documento está bien clasificado si su intento tiene una clasificación de un único candidato igual al tipo
     * esperado, o es un fallo en la extracción cuyo tipo de extracción es el esperado.
     */
    static boolean classifiedCorrectly(DatasetLabel label, Attempt attempt) {
        if (attempt.kind() == Attempt.Kind.COMPLETED) {
            return attempt.classification().size() == 1
                    && attempt.classification().getFirst() == label.expectedType();
        }
        return attempt.kind() == Attempt.Kind.FAILED && attempt.failureStage() == PipelineStage.EXTRACTION
                && attempt.extractionType() == label.expectedType();
    }

    /**
     * Estado observado: el de la validación con resultado {@code EXTRACTED}; {@code UNSUPPORTED}, {@code AMBIGUOUS} o
     * {@code NO_TEXT} con esos resultados; y {@code FAILED}, {@code REJECTED} o {@code ERROR} sin {@code Completed}.
     */
    static String observedStatus(Attempt attempt) {
        if (attempt.kind() != Attempt.Kind.COMPLETED) {
            return attempt.kind().name();
        }
        return switch (attempt.outcome()) {
            case EXTRACTED -> attempt.validationDecision().name();
            case UNSUPPORTED, AMBIGUOUS, NO_TEXT -> attempt.outcome().name();
        };
    }

    /** Extracción del intento si el pipeline la completó; si no, {@code null}. */
    private static ExtractionResult extractionOf(Attempt attempt) {
        return attempt.kind() == Attempt.Kind.COMPLETED && attempt.outcome() == PipelineOutcome.EXTRACTED
                ? attempt.extraction() : null;
    }

    /** Media en milisegundos enteros ({@code HALF_UP}), o {@code null} sin valores. */
    static Long meanMillis(List<Long> values) {
        if (values.isEmpty()) {
            return null;
        }
        long sum = values.stream().mapToLong(Long::longValue).sum();
        return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(values.size()), 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    /** p90 por rango más cercano: el valor en la posición {@code ⌈0,9 × n⌉} de la lista ordenada. */
    static Long p90Millis(List<Long> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<Long> sorted = values.stream().sorted().toList();
        int rank = (int) Math.ceil(0.9 * sorted.size());
        return sorted.get(Math.max(rank, 1) - 1);
    }

    private static ModelMetrics.Tokens tokens(long input, long output, int documents) {
        if (documents == 0) {
            return new ModelMetrics.Tokens(input, output, null, null);
        }
        return new ModelMetrics.Tokens(input, output, mean(input, documents), mean(output, documents));
    }

    private static BigDecimal mean(long value, int count) {
        return BigDecimal.valueOf(value).divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
    }

    /**
     * Mejor relación calidad/coste: el modelo de menor coste por documento entre los que quedan a 2,0 puntos o menos
     * del mejor acierto global por campo; con empate de coste, el de mayor acierto, y después el primero en orden.
     */
    static Optional<String> conclusion(List<ModelMetrics> metrics) {
        Optional<BigDecimal> best = metrics.stream().map(m -> m.fields().percent()).filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
        if (best.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal threshold = best.get().subtract(CONCLUSION_MARGIN);
        ModelMetrics chosen = null;
        for (ModelMetrics candidate : metrics) {
            BigDecimal accuracy = candidate.fields().percent();
            if (accuracy == null || accuracy.compareTo(threshold) < 0 || candidate.costPerDocumentUsd() == null) {
                continue;
            }
            if (chosen == null) {
                chosen = candidate;
                continue;
            }
            int byCost = candidate.costPerDocumentUsd().compareTo(chosen.costPerDocumentUsd());
            if (byCost < 0 || (byCost == 0 && accuracy.compareTo(chosen.fields().percent()) > 0)) {
                chosen = candidate;
            }
        }
        return Optional.ofNullable(chosen).map(ModelMetrics::model);
    }

    private static String text(Object value) {
        return switch (value) {
            case null -> null;
            case BigDecimal decimal -> decimal.toPlainString();
            default -> value.toString();
        };
    }
}
