package com.docintel.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Informe de una ejecución: {@code report.json} y {@code report.md} en su carpeta. Es determinista (sin marcas de tiempo,
 * rutas absolutas, claves ni mensajes de fallo): recalcularlo con los mismos datos da los mismos bytes.
 */
public final class ReportWriter {

    public static final String JSON = "report.json";
    public static final String MARKDOWN = "report.md";

    /**
     * Datos del informe.
     *
     * @param capUsd tope de gasto acumulado con el que se lanzó la orden
     * @param runSpentUsd gasto de esta ejecución (llamadas e imputado de todos sus intentos)
     * @param totalSpentUsd gasto acumulado de todas las ejecuciones de la carpeta de salida
     */
    public record Report(String runId, RunFingerprint fingerprint, BigDecimal capUsd, BigDecimal runSpentUsd,
            BigDecimal totalSpentUsd, EvaluationMetrics.Result result) {}

    static final List<String> NOTES = List.of(
            "Dataset sintético: PDF limpios con tres maquetaciones; los documentos reales serán peores.",
            "El coste es estimado con los precios configurados, no la factura del proveedor.",
            "La clasificación la hace siempre el mismo clasificador; su acierto se da aparte y no es mérito del modelo.",
            "Con pocos documentos, una diferencia de pocos puntos no es concluyente: mira los recuentos absolutos.");

    private ReportWriter() {}

    /** Escribe los dos ficheros en la carpeta de la ejecución. */
    public static void write(Path runDirectory, Report report) {
        try {
            Files.writeString(runDirectory.resolve(JSON), Json.pretty(json(report)), StandardCharsets.UTF_8);
            Files.writeString(runDirectory.resolve(MARKDOWN), markdown(report), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo escribir el informe", e);
        }
    }

    /** Porcentaje con un decimal para el Markdown, o {@code —} sin denominador. */
    public static String percent(Ratio ratio) {
        BigDecimal value = ratio.percent();
        return value == null ? "—" : value.toPlainString() + " %";
    }

    static String money(BigDecimal value) {
        return value == null ? "—" : value.setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    private static String millis(Long value) {
        return value == null ? "—" : value + " ms";
    }

    // ---------------------------------------------------------------- JSON

    static ObjectNode json(Report report) {
        EvaluationMetrics.Result result = report.result();
        ObjectNode root = Json.object();
        root.put("runId", report.runId());
        root.set("configuration", report.fingerprint().toJson());
        root.put("capUsd", report.capUsd());
        root.put("runSpentUsd", report.runSpentUsd());
        root.put("totalSpentUsd", report.totalSpentUsd());
        root.put("datasetSize", result.datasetSize());
        root.set("commonSet", ids(result.commonSet()));
        root.set("commonExtractionSet", ids(result.commonExtractionSet()));
        ArrayNode models = root.putArray("models");
        for (ModelMetrics m : result.metrics()) {
            ObjectNode node = models.addObject();
            node.put("model", m.model());
            node.set("classification", ratio(m.classification()));
            node.set("fields", ratio(m.fields()));
            node.set("fieldsWithValue", ratio(m.fieldsWithValue()));
            node.put("invented", m.invented());
            node.set("lines", ratio(m.lines()));
            node.set("exactLineCount", ratio(m.exactLineCount()));
            node.set("taxBreakdown", ratio(m.taxBreakdown()));
            node.set("unsupportedQuotes", ratio(m.unsupportedQuotes()));
            node.set("decisionAgreement", ratio(m.decisionAgreement()));
            node.set("seededErrors", ratio(m.seededErrors()));
            putLong(node, "latencyMeanMillis", m.latencyMeanMillis());
            putLong(node, "latencyP90Millis", m.latencyP90Millis());
            node.set("extractionTokens", tokens(m.extractionTokens()));
            node.set("classificationTokens", tokens(m.classificationTokens()));
            node.put("totalCostUsd", m.totalCostUsd());
            putDecimal(node, "costPerDocumentUsd", m.costPerDocumentUsd());
            ObjectNode byPath = node.putObject("failuresByPath");
            m.failuresByPath().keySet().stream().sorted().forEach(path -> {
                ObjectNode counts = byPath.putObject(path);
                m.failuresByPath().get(path).entrySet().stream().sorted(Map.Entry.comparingByKey())
                        .forEach(entry -> counts.put(entry.getKey().name(), entry.getValue()));
            });
        }
        if (result.conclusion().isPresent()) {
            root.put("conclusion", result.conclusion().get());
        } else {
            root.putNull("conclusion");
        }
        ArrayNode failures = root.putArray("fieldFailures");
        for (EvaluationMetrics.FieldFailure failure : result.failures()) {
            ObjectNode node = failures.addObject();
            node.put("docId", failure.docId());
            node.put("model", failure.model());
            node.put("path", failure.path());
            node.put("result", failure.result().name());
            putText(node, "expected", failure.expected());
            putText(node, "actual", failure.actual());
        }
        ArrayNode documents = root.putArray("documents");
        for (EvaluationMetrics.DocumentDetail detail : result.documents()) {
            ObjectNode node = documents.addObject();
            node.put("docId", detail.docId());
            node.put("expectedType", detail.expectedType().name());
            node.put("expectedDecision", detail.expectedDecision().name());
            node.put("inCommonSet", detail.inCommonSet());
            node.put("inCommonExtractionSet", detail.inCommonExtractionSet());
            ArrayNode perModel = node.putArray("models");
            for (EvaluationMetrics.DocumentModelDetail model : detail.models()) {
                ObjectNode item = perModel.addObject();
                item.put("model", model.model());
                item.put("hasFinalAttempt", model.hasFinalAttempt());
                item.put("classifiedCorrectly", model.classifiedCorrectly());
                putText(item, "observed", model.observed());
                ObjectNode counts = item.putObject("fieldResults");
                for (FieldResult fieldResult : FieldResult.values()) {
                    counts.put(fieldResult.name(), model.fieldCounts().getOrDefault(fieldResult, 0));
                }
            }
        }
        ArrayNode notes = root.putArray("notes");
        NOTES.forEach(notes::add);
        return root;
    }

    private static ObjectNode ids(List<String> ids) {
        ObjectNode node = Json.object();
        node.put("count", ids.size());
        ArrayNode list = node.putArray("documents");
        ids.forEach(list::add);
        return node;
    }

    private static ObjectNode ratio(Ratio ratio) {
        ObjectNode node = Json.object();
        node.put("numerator", ratio.numerator());
        node.put("denominator", ratio.denominator());
        putDecimal(node, "percent", ratio.percent());
        return node;
    }

    private static ObjectNode tokens(ModelMetrics.Tokens tokens) {
        ObjectNode node = Json.object();
        node.put("input", tokens.input());
        node.put("output", tokens.output());
        putDecimal(node, "meanInputPerDocument", tokens.meanInputPerDocument());
        putDecimal(node, "meanOutputPerDocument", tokens.meanOutputPerDocument());
        return node;
    }

    private static void putDecimal(ObjectNode node, String key, BigDecimal value) {
        if (value == null) {
            node.putNull(key);
        } else {
            node.put(key, value);
        }
    }

    private static void putLong(ObjectNode node, String key, Long value) {
        if (value == null) {
            node.putNull(key);
        } else {
            node.put(key, value);
        }
    }

    private static void putText(ObjectNode node, String key, String value) {
        if (value == null) {
            node.putNull(key);
        } else {
            node.put(key, value);
        }
    }

    // ---------------------------------------------------------------- Markdown

    static String markdown(Report report) {
        EvaluationMetrics.Result result = report.result();
        RunFingerprint f = report.fingerprint();
        StringBuilder md = new StringBuilder();
        md.append("# Evaluación de modelos: ").append(report.runId()).append("\n\n");

        md.append("## Configuración\n\n");
        md.append("- Dataset: ").append(f.datasetVersion()).append(" (manifiesto `").append(f.manifestSha256())
                .append("`)\n");
        md.append("- Modelos: ").append(String.join(", ", f.models())).append("\n");
        md.append("- Clasificador: ").append(f.classifierModel()).append("\n");
        md.append("- Proveedor: ").append(f.provider()).append(", effort ").append(f.effort()).append(", max_tokens ")
                .append(f.maxTokens()).append(", reintentos ").append(f.maxRetries()).append(", tiempo máximo ")
                .append(f.timeoutSeconds()).append(" s\n");
        md.append("- Prompts: factura ").append(f.invoicePromptVersion()).append(", albarán ")
                .append(f.deliveryNotePromptVersion()).append(" (`").append(f.promptsSha256()).append("`)\n");
        md.append("- Tope de gasto acumulado: ").append(money(report.capUsd())).append(" USD; gasto de esta ejecución: ")
                .append(money(report.runSpentUsd())).append(" USD; gasto acumulado de todas: ")
                .append(money(report.totalSpentUsd())).append(" USD\n");
        md.append("- Conjunto común: ").append(result.commonSet().size()).append(" de ").append(result.datasetSize())
                .append(" documentos\n");
        md.append("- Conjunto común de extracción: ").append(result.commonExtractionSet().size()).append(" de ")
                .append(result.datasetSize()).append(" documentos\n\n");

        md.append("## Tabla comparativa\n\n");
        md.append("| Modelo | Clasificación | Campos | Campos con valor | Inventados | Líneas | Líneas exactas | "
                + "Desglose IVA | Citas sin respaldo | Acuerdo decisión | Errores sembrados | Latencia media | "
                + "Latencia p90 | Tokens extracción (entrada/salida) | Coste total (USD) | Coste por documento (USD) |\n");
        md.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (ModelMetrics m : result.metrics()) {
            md.append("| ").append(m.model())
                    .append(" | ").append(cell(m.classification()))
                    .append(" | ").append(cell(m.fields()))
                    .append(" | ").append(cell(m.fieldsWithValue()))
                    .append(" | ").append(m.invented())
                    .append(" | ").append(cell(m.lines()))
                    .append(" | ").append(cell(m.exactLineCount()))
                    .append(" | ").append(cell(m.taxBreakdown()))
                    .append(" | ").append(cell(m.unsupportedQuotes()))
                    .append(" | ").append(cell(m.decisionAgreement()))
                    .append(" | ").append(cell(m.seededErrors()))
                    .append(" | ").append(millis(m.latencyMeanMillis()))
                    .append(" | ").append(millis(m.latencyP90Millis()))
                    .append(" | ").append(m.extractionTokens().input()).append(" / ")
                    .append(m.extractionTokens().output())
                    .append(" | ").append(money(m.totalCostUsd()))
                    .append(" | ").append(money(m.costPerDocumentUsd()))
                    .append(" |\n");
        }
        md.append("\nLa clasificación la hace el mismo clasificador para los tres modelos y se calcula sobre el conjunto "
                + "común; el resto de la calidad, sobre el conjunto común de extracción.\n\n");

        md.append("## Conclusión automática\n\n");
        md.append(result.conclusion()
                .map(model -> "Mejor relación calidad/coste: **" + model + "** (menor coste por documento entre los "
                        + "modelos a 2,0 puntos o menos del mejor acierto global por campo).")
                .orElse("Sin conclusión: no hay aciertos por campo que comparar."))
                .append("\n\n");

        md.append("## Campos que falla cada modelo\n\n");
        boolean any = false;
        StringBuilder table = new StringBuilder("| Campo | Modelo | OMITIDO | INVENTADO | DISTINTO | SIN_EXTRACCION |\n"
                + "|---|---|---|---|---|---|\n");
        List<String> paths = result.metrics().stream().flatMap(m -> m.failuresByPath().keySet().stream()).distinct()
                .sorted().toList();
        for (String path : paths) {
            for (ModelMetrics m : result.metrics()) {
                Map<FieldResult, Integer> counts = m.failuresByPath().get(path);
                if (counts == null) {
                    continue;
                }
                any = true;
                table.append("| ").append(path).append(" | ").append(m.model());
                for (FieldResult r : List.of(FieldResult.OMITIDO, FieldResult.INVENTADO, FieldResult.DISTINTO,
                        FieldResult.SIN_EXTRACCION)) {
                    table.append(" | ").append(counts.getOrDefault(r, 0));
                }
                table.append(" |\n");
            }
        }
        md.append(any ? table : new StringBuilder("Ningún campo de cabecera fallado.\n")).append("\n");

        md.append("## Detalle de los fallos\n\n");
        if (result.failures().isEmpty()) {
            md.append("Sin fallos.\n\n");
        } else {
            md.append("| Documento | Modelo | Campo | Resultado | Esperado | Extraído |\n|---|---|---|---|---|---|\n");
            for (EvaluationMetrics.FieldFailure failure : result.failures()) {
                md.append("| ").append(failure.docId()).append(" | ").append(failure.model()).append(" | ")
                        .append(failure.path()).append(" | ").append(failure.result().name()).append(" | ")
                        .append(escape(failure.expected())).append(" | ").append(escape(failure.actual()))
                        .append(" |\n");
            }
            md.append("\n");
        }

        md.append("## Documentos\n\n");
        md.append("| Documento | Tipo esperado | Decisión esperada | Conjunto común | Conjunto de extracción");
        result.models().forEach(model -> md.append(" | ").append(model));
        md.append(" |\n|---|---|---|---|---");
        result.models().forEach(model -> md.append("|---"));
        md.append("|\n");
        for (EvaluationMetrics.DocumentDetail detail : result.documents()) {
            md.append("| ").append(detail.docId()).append(" | ").append(detail.expectedType().name()).append(" | ")
                    .append(detail.expectedDecision().name()).append(" | ").append(detail.inCommonSet() ? "sí" : "no")
                    .append(" | ").append(detail.inCommonExtractionSet() ? "sí" : "no");
            for (EvaluationMetrics.DocumentModelDetail model : detail.models()) {
                md.append(" | ").append(model.observed() == null ? "—" : model.observed());
            }
            md.append(" |\n");
        }
        md.append("\n## Notas\n\n");
        NOTES.forEach(note -> md.append("- ").append(note).append("\n"));
        return md.toString();
    }

    private static String cell(Ratio ratio) {
        return percent(ratio) + " (" + ratio.numerator() + "/" + ratio.denominator() + ")";
    }

    private static String escape(String value) {
        if (value == null) {
            return "—";
        }
        return value.replace("|", "\\|").replaceAll("[\\r\\n]+", " ");
    }
}
