package com.docintel.evaluation;

import com.docintel.document.DocumentStatus;
import com.docintel.document.LlmCall;
import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineResult;
import com.docintel.document.PipelineStage;
import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessedPage;
import com.docintel.processing.ProcessingWarning;
import com.docintel.processing.TextSource;
import com.docintel.processing.WarningCode;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import com.docintel.validation.ValidationDecision;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Intento de un par (documento, modelo): lo que devolvió el pipeline, sin el mensaje de los fallos ni rutas. Un intento
 * es definitivo ({@code isFinal}) si el par ya tiene su resultado: {@code COMPLETED}, {@code REJECTED} o {@code FAILED}
 * por un motivo que depende del modelo.
 *
 * <p>Los componentes que no aplican son {@code null} (o listas vacías).
 *
 * @param kind tipo de resultado: {@code COMPLETED}, {@code REJECTED}, {@code FAILED} o {@code ERROR} (excepción
 *     inesperada, sin resultado del pipeline o sin poder registrarlo)
 * @param classification candidatos de la clasificación, vacía si no la hay
 * @param extractionType tipo con el que se pidió la extracción ({@code ProcessingStep.Extraction}), o {@code null}
 * @param imputedCostUsd coste imputado a llamadas que pueden haberse cobrado sin metadatos
 */
public record Attempt(
        String docId,
        String model,
        Phase phase,
        boolean isFinal,
        Instant recordedAt,
        Kind kind,
        PipelineOutcome outcome,
        DocumentStatus status,
        String rejectionCode,
        PipelineStage failureStage,
        ExtractionFailureReason failureReason,
        List<DocumentType> classification,
        String classificationReason,
        DocumentType extractionType,
        ExtractionResult extraction,
        ValidationDecision validationDecision,
        List<ExpectedFinding> findings,
        List<PageInfo> pages,
        List<WarningInfo> warnings,
        List<CallInfo> calls,
        BigDecimal imputedCostUsd) {

    /** Tipo de resultado del intento. */
    public enum Kind { COMPLETED, REJECTED, FAILED, ERROR }

    /** Motivos de fallo que dependen del modelo: el intento es definitivo. */
    public static final Set<ExtractionFailureReason> MODEL_FAILURES = Set.of(ExtractionFailureReason.TRUNCATED,
            ExtractionFailureReason.REFUSED, ExtractionFailureReason.EMPTY_RESPONSE,
            ExtractionFailureReason.INVALID_RESPONSE);
    /** Motivos que paran la ejecución para reanudarla después. */
    public static final Set<ExtractionFailureReason> INTERRUPTING = Set.of(ExtractionFailureReason.RATE_LIMITED,
            ExtractionFailureReason.PROVIDER_UNAVAILABLE, ExtractionFailureReason.TIMEOUT);
    /** Motivos que abortan la ejecución. */
    public static final Set<ExtractionFailureReason> ABORTING = Set.of(ExtractionFailureReason.NOT_CONFIGURED,
            ExtractionFailureReason.AUTHENTICATION_FAILED, ExtractionFailureReason.REQUEST_REJECTED);
    /** Motivos que la API no cobra: sin metadatos no imputan nada. */
    private static final Set<ExtractionFailureReason> NOT_CHARGED = Set.of(ExtractionFailureReason.RATE_LIMITED,
            ExtractionFailureReason.AUTHENTICATION_FAILED, ExtractionFailureReason.NOT_CONFIGURED,
            ExtractionFailureReason.REQUEST_REJECTED);

    /** Página procesada: número, origen del texto y caracteres. */
    public record PageInfo(int number, TextSource source, int chars) {}

    /** Aviso del procesado: código y página (o {@code null}). */
    public record WarningInfo(WarningCode code, Integer page) {}

    /** Llamada al LLM con sus metadatos; {@code costUsd} es {@code null} si no se conoce. */
    public record CallInfo(PipelineStage stage, String provider, String model, String promptVersion, long inputTokens,
            long outputTokens, long latencyMillis, BigDecimal costUsd) {

        static CallInfo of(LlmCall call) {
            ExtractionMetadata m = call.metadata();
            return new CallInfo(call.stage(), m.provider(), m.model(), m.promptVersion(), m.inputTokens(),
                    m.outputTokens(), m.latencyMillis(), m.estimatedCostUsd());
        }
    }

    /** Lo que identifica un intento al registrarlo. */
    public record Context(String docId, String model, Phase phase, Instant recordedAt, WorstCase worstCase) {}

    public Attempt {
        Objects.requireNonNull(docId, "docId");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(recordedAt, "recordedAt");
        Objects.requireNonNull(kind, "kind");
        classification = List.copyOf(classification);
        findings = List.copyOf(findings);
        pages = List.copyOf(pages);
        warnings = List.copyOf(warnings);
        calls = List.copyOf(calls);
        Objects.requireNonNull(imputedCostUsd, "imputedCostUsd");
    }

    /** Coste del intento: sus llamadas (las de coste desconocido cuentan 0) más el coste imputado. */
    public BigDecimal cost() {
        return callsCost().add(imputedCostUsd);
    }

    /** Suma del coste de las llamadas. */
    public BigDecimal callsCost() {
        return calls.stream().map(CallInfo::costUsd).filter(Objects::nonNull).reduce(BigDecimal.ZERO,
                BigDecimal::add);
    }

    /** Llamadas de una etapa. */
    public List<CallInfo> calls(PipelineStage stage) {
        return calls.stream().filter(call -> call.stage() == stage).toList();
    }

    /** Intento a partir del resultado del pipeline. */
    public static Attempt from(PipelineResult result, Context context, DocumentType extractionType) {
        return switch (result) {
            case PipelineResult.Completed completed -> new Attempt(context.docId(), context.model(), context.phase(),
                    true, context.recordedAt(), Kind.COMPLETED, completed.outcome(), completed.status(), null, null,
                    null,
                    completed.classification().map(ClassificationResult::candidates).orElse(List.of()),
                    completed.classification().map(ClassificationResult::reason).orElse(null), extractionType,
                    completed.extraction().orElse(null),
                    completed.validation().map(v -> v.decision()).orElse(null),
                    completed.validation().map(v -> findings(v.findings())).orElse(List.of()),
                    pages(completed.processing()), warnings(completed.processing()),
                    completed.usage().calls().stream().map(CallInfo::of).toList(), BigDecimal.ZERO);
            case PipelineResult.Rejected rejected -> new Attempt(context.docId(), context.model(), context.phase(),
                    true, context.recordedAt(), Kind.REJECTED, null, null, rejected.code().name(), null, null,
                    List.of(), null, extractionType, null, null, List.of(), List.of(), List.of(), List.of(),
                    BigDecimal.ZERO);
            case PipelineResult.Failed failed -> new Attempt(context.docId(), context.model(), context.phase(),
                    MODEL_FAILURES.contains(failed.reason()), context.recordedAt(), Kind.FAILED, null, null, null,
                    failed.stage(), failed.reason(), List.of(), null, extractionType, null, null, List.of(),
                    List.of(), List.of(), failed.usage().calls().stream().map(CallInfo::of).toList(),
                    imputed(failed, context.worstCase()));
        };
    }

    /**
     * Intento no definitivo tras una excepción inesperada: con las llamadas que se conozcan del resultado (ninguna si
     * no lo hubo) y, sin resultado, el peor caso del par como coste imputado.
     */
    public static Attempt unexpected(Context context, PipelineResult result, DocumentType extractionType) {
        List<CallInfo> calls = switch (result) {
            case null -> List.of();
            case PipelineResult.Completed completed -> completed.usage().calls().stream().map(CallInfo::of).toList();
            case PipelineResult.Failed failed -> failed.usage().calls().stream().map(CallInfo::of).toList();
            case PipelineResult.Rejected rejected -> List.of();
        };
        BigDecimal imputed = switch (result) {
            case null -> context.worstCase().total();
            case PipelineResult.Failed failed -> imputed(failed, context.worstCase());
            default -> BigDecimal.ZERO;
        };
        return new Attempt(context.docId(), context.model(), context.phase(), false, context.recordedAt(), Kind.ERROR,
                null, null, null, null, null, List.of(), null, extractionType, null, null, List.of(), List.of(),
                List.of(), calls, imputed);
    }

    /**
     * Peor caso de la llamada que falló si no trajo metadatos y su motivo puede cobrarse (todos salvo
     * {@code RATE_LIMITED}, {@code AUTHENTICATION_FAILED}, {@code NOT_CONFIGURED} y {@code REQUEST_REJECTED}); si no, 0.
     */
    static BigDecimal imputed(PipelineResult.Failed failed, WorstCase worstCase) {
        boolean hasMetadata = failed.usage().calls().stream().anyMatch(call -> call.stage() == failed.stage());
        if (hasMetadata || NOT_CHARGED.contains(failed.reason())) {
            return BigDecimal.ZERO;
        }
        return failed.stage() == PipelineStage.CLASSIFICATION ? worstCase.classification() : worstCase.extraction();
    }

    private static List<ExpectedFinding> findings(List<Finding> findings) {
        return findings.stream().map(f -> new ExpectedFinding(f.code(), f.path())).toList();
    }

    private static List<PageInfo> pages(ProcessedDocument document) {
        return document.pages().stream()
                .map((ProcessedPage page) -> new PageInfo(page.number(), page.source(), page.text().length()))
                .toList();
    }

    private static List<WarningInfo> warnings(ProcessedDocument document) {
        return document.warnings().stream().map((ProcessingWarning w) -> new WarningInfo(w.code(), w.page()))
                .toList();
    }

    // ---------------------------------------------------------------- JSON

    /** Intento como objeto JSON (una línea de {@code attempts.jsonl}). */
    public ObjectNode toJson() {
        ObjectNode node = Json.object();
        node.put("docId", docId);
        node.put("model", model);
        node.put("phase", phase.name());
        node.put("final", isFinal);
        node.put("recordedAt", recordedAt.toString());
        node.put("kind", kind.name());
        putName(node, "outcome", outcome);
        putName(node, "status", status);
        if (rejectionCode == null) {
            node.putNull("rejectionCode");
        } else {
            node.put("rejectionCode", rejectionCode);
        }
        if (failureStage == null) {
            node.putNull("failure");
        } else {
            ObjectNode failure = node.putObject("failure");
            failure.put("stage", failureStage.name());
            failure.put("reason", failureReason.name());
        }
        if (classification.isEmpty()) {
            node.putNull("classification");
        } else {
            ObjectNode value = node.putObject("classification");
            ArrayNode candidates = value.putArray("candidates");
            classification.forEach(type -> candidates.add(type.name()));
            value.put("reason", classificationReason);
        }
        putName(node, "extractionType", extractionType);
        if (extraction == null) {
            node.putNull("extraction");
        } else {
            node.set("extraction", ExtractionJson.write(extraction));
        }
        if (validationDecision == null) {
            node.putNull("validation");
        } else {
            ObjectNode validation = node.putObject("validation");
            validation.put("decision", validationDecision.name());
            ArrayNode list = validation.putArray("findings");
            for (ExpectedFinding finding : findings) {
                ObjectNode item = list.addObject();
                item.put("code", finding.code().name());
                item.put("path", finding.path());
            }
        }
        ArrayNode pageList = node.putArray("pages");
        for (PageInfo page : pages) {
            ObjectNode item = pageList.addObject();
            item.put("number", page.number());
            item.put("source", page.source().name());
            item.put("chars", page.chars());
        }
        ArrayNode warningList = node.putArray("warnings");
        for (WarningInfo warning : warnings) {
            ObjectNode item = warningList.addObject();
            item.put("code", warning.code().name());
            if (warning.page() == null) {
                item.putNull("page");
            } else {
                item.put("page", warning.page());
            }
        }
        ArrayNode callList = node.putArray("calls");
        for (CallInfo call : calls) {
            ObjectNode item = callList.addObject();
            item.put("stage", call.stage().name());
            item.put("provider", call.provider());
            item.put("model", call.model());
            item.put("promptVersion", call.promptVersion());
            item.put("inputTokens", call.inputTokens());
            item.put("outputTokens", call.outputTokens());
            item.put("latencyMillis", call.latencyMillis());
            if (call.costUsd() == null) {
                item.putNull("costUsd");
            } else {
                item.put("costUsd", call.costUsd());
            }
        }
        node.put("imputedCostUsd", imputedCostUsd);
        return node;
    }

    private static void putName(ObjectNode node, String key, Enum<?> value) {
        if (value == null) {
            node.putNull(key);
        } else {
            node.put(key, value.name());
        }
    }

    private static final Set<String> KEYS = Set.of("docId", "model", "phase", "final", "recordedAt", "kind",
            "outcome", "status", "rejectionCode", "failure", "classification", "extractionType", "extraction",
            "validation", "pages", "warnings", "calls", "imputedCostUsd");

    /**
     * Lee un intento.
     *
     * @throws IllegalArgumentException si el JSON no tiene la forma de un intento
     */
    public static Attempt fromJson(JsonNode node) {
        String w = "intento";
        Json.requireObject(node, w, KEYS);
        Json.requireKeys(node, w, List.copyOf(KEYS));
        try {
            JsonNode failure = node.get("failure");
            PipelineStage stage = null;
            ExtractionFailureReason reason = null;
            if (!failure.isNull()) {
                stage = PipelineStage.valueOf(Json.text(failure, "stage", w));
                reason = ExtractionFailureReason.valueOf(Json.text(failure, "reason", w));
            }
            List<DocumentType> candidates = new ArrayList<>();
            String classificationReason = null;
            JsonNode classification = node.get("classification");
            if (!classification.isNull()) {
                for (JsonNode candidate : Json.list(classification, "candidates", w)) {
                    candidates.add(DocumentType.fromText(candidate.stringValue()));
                }
                classificationReason = Json.optionalText(classification, "reason", w);
            }
            DocumentType extractionType = enumOrNull(node, "extractionType", DocumentType.class);
            ExtractionResult extraction = null;
            if (!node.get("extraction").isNull()) {
                if (extractionType == null) {
                    throw new IllegalArgumentException("una extracción necesita extractionType");
                }
                extraction = ExtractionJson.read(extractionType, node.get("extraction"));
            }
            ValidationDecision decision = null;
            List<ExpectedFinding> findings = new ArrayList<>();
            JsonNode validation = node.get("validation");
            if (!validation.isNull()) {
                decision = ValidationDecision.valueOf(Json.text(validation, "decision", w));
                for (JsonNode finding : Json.list(validation, "findings", w)) {
                    findings.add(new ExpectedFinding(FindingCode.valueOf(Json.text(finding, "code", w)),
                            Json.text(finding, "path", w)));
                }
            }
            List<PageInfo> pages = new ArrayList<>();
            for (JsonNode page : Json.list(node, "pages", w)) {
                pages.add(new PageInfo((int) Json.integer(page, "number", w),
                        TextSource.valueOf(Json.text(page, "source", w)), (int) Json.integer(page, "chars", w)));
            }
            List<WarningInfo> warnings = new ArrayList<>();
            for (JsonNode warning : Json.list(node, "warnings", w)) {
                JsonNode page = warning.get("page");
                warnings.add(new WarningInfo(WarningCode.valueOf(Json.text(warning, "code", w)),
                        page == null || page.isNull() ? null : (int) Json.integer(warning, "page", w)));
            }
            List<CallInfo> calls = new ArrayList<>();
            for (JsonNode call : Json.list(node, "calls", w)) {
                calls.add(new CallInfo(PipelineStage.valueOf(Json.text(call, "stage", w)),
                        Json.text(call, "provider", w), Json.text(call, "model", w),
                        Json.text(call, "promptVersion", w), Json.integer(call, "inputTokens", w),
                        Json.integer(call, "outputTokens", w), Json.integer(call, "latencyMillis", w),
                        Json.optionalDecimal(call, "costUsd", w)));
            }
            return new Attempt(Json.text(node, "docId", w), Json.text(node, "model", w),
                    Phase.valueOf(Json.text(node, "phase", w)), Json.bool(node, "final", w),
                    Instant.parse(Json.text(node, "recordedAt", w)), Kind.valueOf(Json.text(node, "kind", w)),
                    enumOrNull(node, "outcome", PipelineOutcome.class), enumOrNull(node, "status", DocumentStatus.class),
                    Json.optionalText(node, "rejectionCode", w), stage, reason, candidates, classificationReason,
                    extractionType, extraction, decision, findings, pages, warnings, calls,
                    Json.decimal(node, "imputedCostUsd", w));
        } catch (RuntimeException e) {
            if (e instanceof IllegalArgumentException) {
                throw e;
            }
            throw new IllegalArgumentException("intento no válido: " + e.getClass().getSimpleName());
        }
    }

    private static <E extends Enum<E>> E enumOrNull(JsonNode node, String key, Class<E> type) {
        String value = Json.optionalText(node, key, "intento");
        return value == null ? null : Enum.valueOf(type, value);
    }
}
