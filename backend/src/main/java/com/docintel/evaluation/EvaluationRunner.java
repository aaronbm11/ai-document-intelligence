package com.docintel.evaluation;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentPipelineProperties;
import com.docintel.document.PipelineResult;
import com.docintel.document.ProcessingStep;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractorFactory;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractorSettings;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.TokenPrice;
import com.docintel.processing.PdfProcessingOutcome;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.TextSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Ejecutor de la evaluación (decisiones 6 a 8 del diseño), sin Spring: carga el dataset, procesa los PDF, enseña el
 * plan o, con confirmación, lleva cada par (documento, modelo) pendiente por un {@link DocumentPipeline} con el
 * extractor de ese modelo, registra cada intento y escribe el informe.
 *
 * <p>La salida para la persona va a {@code out}, línea a línea; nunca lleva la clave ni el mensaje de los fallos.
 */
public final class EvaluationRunner {

    /** Modelos comparados, en el orden en que se ejecutan dentro de cada documento. */
    public static final List<String> MODELS = List.of("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5");

    /** Coste de una fase por modelo: pares pendientes, coste esperado y de peor caso ({@code null} sin precio). */
    public record ModelPlan(String model, int pending, BigDecimal expectedUsd, BigDecimal worstCaseUsd) {}

    /**
     * Plan de una fase, o proyección de la pasada completa tras la piloto.
     *
     * @param scannedWithoutOcr ids de los escaneados con alguna página sin origen {@code OCR}
     * @param confirmCommand orden exacta para lanzar la fase con confirmación
     */
    public record Plan(Phase phase, List<ModelPlan> models, BigDecimal totalSpentUsd, BigDecimal capUsd,
            boolean keyConfigured, List<String> scannedWithoutOcr, String confirmCommand) {

        public Plan {
            models = List.copyOf(models);
            scannedWithoutOcr = List.copyOf(scannedWithoutOcr);
        }
    }

    /**
     * Resultado de la orden.
     *
     * @param plan el plan, solo sin confirmación
     * @param projection la proyección de la pasada completa, solo tras una piloto completada
     */
    public record RunResult(RunStatus status, String message, Optional<Plan> plan, Optional<Plan> projection) {}

    private record Prepared(DatasetDocument document, byte[] pdf, ProcessedDocument processed, long chars) {}

    private final PdfTextExtractor pdfTextExtractor;
    private final DocumentClassifier classifier;
    private final DocumentExtractorFactory factory;
    private final Clock clock;
    private final Consumer<String> out;

    public EvaluationRunner(PdfTextExtractor pdfTextExtractor, DocumentClassifier classifier,
            DocumentExtractorFactory factory, Clock clock, Consumer<String> out) {
        this.pdfTextExtractor = Objects.requireNonNull(pdfTextExtractor, "pdfTextExtractor");
        this.classifier = Objects.requireNonNull(classifier, "classifier");
        this.factory = Objects.requireNonNull(factory, "factory");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.out = Objects.requireNonNull(out, "out");
    }

    /** Ejecuta la orden. Las excepciones inesperadas del pipeline se propagan tras registrar el intento. */
    public RunResult run(EvaluationCommand command) {
        Path runDirectory = command.out().resolve(command.run());
        if (command.phase() == Phase.REPORT) {
            return report(command, runDirectory);
        }

        Dataset dataset;
        try {
            dataset = DatasetReader.read(command.dataset());
        } catch (RuntimeException e) {
            return refused("No se puede cargar el dataset: " + e.getMessage());
        }
        Map<String, Prepared> prepared = new LinkedHashMap<>();
        for (DatasetDocument document : dataset.documents()) {
            byte[] pdf = read(document.pdf());
            PdfProcessingOutcome outcome = pdfTextExtractor.process(pdf, document.id() + ".pdf");
            if (!(outcome instanceof PdfProcessingOutcome.Processed processed)) {
                return refused("El PDF de " + document.id() + " no se puede procesar");
            }
            long chars = processed.document().pageTexts().values().stream().mapToLong(String::length).sum();
            prepared.put(document.id(), new Prepared(document, pdf, processed.document(), chars));
        }
        List<DatasetDocument> phaseDocuments = dataset.documents().stream()
                .filter(d -> command.phase() == Phase.FULL || d.pilot()).toList();
        // Todos los escaneados del dataset, no solo los de la fase: sin OCR, la evaluación no sería válida.
        List<String> scannedWithoutOcr = dataset.documents().stream()
                .filter(d -> d.label().scanned())
                .filter(d -> prepared.get(d.id()).processed().pages().stream()
                        .anyMatch(page -> page.source() != TextSource.OCR))
                .map(DatasetDocument::id).toList();

        Path attemptsFile = runDirectory.resolve(AttemptLog.FILE);
        List<Attempt> attempts;
        BigDecimal spent;
        try {
            AttemptLog.ReadResult own = AttemptLog.read(attemptsFile);
            attempts = new ArrayList<>(own.attempts());
            spent = AttemptLog.totalSpent(command.out());
            AttemptLog.warnings(command.out()).forEach(warning -> out.accept("Aviso: " + warning));
        } catch (RuntimeException e) {
            return refused(e.getMessage());
        }

        ExtractorSettings settings = factory.settings();
        Optional<String> classifierModel = classifier.model().map(LlmModel::model);
        Map<String, TokenPrice> prices = new HashMap<>();
        for (String model : MODELS) {
            factory.price(model).ifPresent(price -> prices.put(model, price));
        }
        TokenPrice classifierPrice = classifierModel.flatMap(factory::price).orElse(null);

        if (!command.confirmSpend()) {
            Plan plan = plan(command.phase(), command, phaseDocuments, prepared, attempts, prices, classifierPrice,
                    spent, settings, scannedWithoutOcr);
            print(plan, "Plan de la fase " + phaseName(command.phase()) + " (no se ha llamado al LLM ni escrito nada)");
            return new RunResult(RunStatus.PLANNED, "Plan sin gasto", Optional.of(plan), Optional.empty());
        }

        // Comprobaciones antes de gastar.
        if (!settings.configured()) {
            return refused("La clave del proveedor no está configurada: exporta ANTHROPIC_API_KEY en la shell de la"
                    + " orden");
        }
        if (settings.maxRetries() != 0) {
            return refused("Los reintentos del SDK están activados (max-retries=" + settings.maxRetries()
                    + "): la evaluación necesita max-retries=0");
        }
        if (classifierModel.isEmpty()) {
            return refused("El clasificador no informa de su modelo");
        }
        if (classifierPrice == null) {
            return refused("No hay precio para el modelo del clasificador " + classifierModel.get());
        }
        for (String model : MODELS) {
            if (!prices.containsKey(model)) {
                return refused("No hay precio para el modelo " + model);
            }
        }
        if (!scannedWithoutOcr.isEmpty()) {
            return refused("El escaneado " + scannedWithoutOcr.getFirst() + " tiene páginas sin origen OCR: instala"
                    + " Tesseract o revisa su configuración");
        }
        RunFingerprint fingerprint = RunFingerprint.of(dataset, MODELS, classifierModel.get(), settings);
        Path fingerprintFile = runDirectory.resolve(RunFingerprint.FILE);
        if (Files.exists(fingerprintFile)) {
            RunFingerprint stored;
            try {
                stored = RunFingerprint.fromJson(Json.parse(Files.readString(fingerprintFile)));
            } catch (IOException | RuntimeException e) {
                return refused("El run.json de la ejecución " + command.run() + " no se puede leer");
            }
            List<String> differences = stored.differences(fingerprint);
            if (!differences.isEmpty()) {
                return refused("La huella de la ejecución " + command.run() + " es distinta: cambian "
                        + String.join(", ", differences) + ". Usa otro --run");
            }
        }
        if (command.phase() == Phase.FULL) {
            Map<String, Attempt> finals = finals(attempts);
            for (DatasetDocument document : dataset.documents()) {
                if (!document.pilot()) {
                    continue;
                }
                for (String model : MODELS) {
                    Attempt attempt = finals.get(key(document.id(), model));
                    if (attempt == null || attempt.kind() != Attempt.Kind.COMPLETED) {
                        return refused("La piloto de la ejecución " + command.run() + " no está terminada: el par ("
                                + document.id() + ", " + model + ") no tiene un intento definitivo COMPLETED");
                    }
                }
            }
        }

        // Ejecución.
        try {
            Files.createDirectories(runDirectory);
            if (!Files.exists(fingerprintFile)) {
                Files.writeString(fingerprintFile, Json.pretty(fingerprint.toJson()), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo preparar la carpeta de la ejecución", e);
        }
        AttemptLog.repairTail(attemptsFile);

        Map<String, DocumentPipeline> pipelines = new HashMap<>();
        Map<String, Attempt> finals = finals(attempts);
        RunStatus status = RunStatus.COMPLETED;
        String message = "Fase " + phaseName(command.phase()) + " terminada";
        loop:
        for (DatasetDocument document : phaseDocuments) {
            Prepared doc = prepared.get(document.id());
            for (String model : MODELS) {
                if (finals.containsKey(key(document.id(), model))) {
                    continue;
                }
                WorstCase worst = CostEstimate.worstCase(doc.chars(), prices.get(model), classifierPrice,
                        settings.maxTokens());
                if (!CostEstimate.withinCap(spent, worst.total(), command.maxUsd())) {
                    status = RunStatus.CAP_REACHED;
                    message = "Tope alcanzado: gastado " + spent.toPlainString() + " USD y el par (" + document.id()
                            + ", " + model + ") podría costar hasta " + worst.total().toPlainString() + " USD con un"
                            + " tope de " + command.maxUsd().toPlainString() + " USD";
                    break loop;
                }
                DocumentPipeline pipeline = pipelines.computeIfAbsent(model, m -> new DocumentPipeline(
                        pdfTextExtractor, classifier, factory.forModel(m), DocumentPipelineProperties.defaults()));
                Attempt attempt = runPair(pipeline, doc, model, command.phase(), worst, attemptsFile);
                attempts.add(attempt);
                spent = spent.add(attempt.cost());
                out.accept("Par (" + document.id() + ", " + model + "): " + describe(attempt) + "; gastado "
                        + spent.toPlainString() + " USD");
                if (attempt.isFinal()) {
                    finals.put(key(document.id(), model), attempt);
                    continue;
                }
                if (Attempt.INTERRUPTING.contains(attempt.failureReason())) {
                    status = RunStatus.INTERRUPTED;
                    message = "Ejecución interrumpida por " + attempt.failureReason() + " en (" + document.id() + ", "
                            + model + "): reanúdala con la misma orden";
                } else {
                    status = RunStatus.ABORTED;
                    message = "Ejecución abortada por " + attempt.failureReason() + " en (" + document.id() + ", "
                            + model + "): revisa la causa antes de seguir";
                }
                break loop;
            }
        }

        writeReport(command, runDirectory, dataset, fingerprint, attempts);
        out.accept(message);
        printSpentByModel(attempts);
        out.accept("Gasto acumulado de todas las ejecuciones: " + spent.toPlainString() + " USD (tope "
                + command.maxUsd().toPlainString() + " USD)");
        Optional<Plan> projection = Optional.empty();
        if (status == RunStatus.COMPLETED && command.phase() == Phase.PILOT) {
            Plan plan = plan(Phase.FULL, command, dataset.documents(), prepared, attempts, prices, classifierPrice,
                    spent, settings, scannedWithoutOcr);
            print(plan, "Proyección de la fase full (no se lanza: necesita una orden nueva)");
            projection = Optional.of(plan);
        }
        return new RunResult(status, message, Optional.empty(), projection);
    }

    /** Lleva un par por el pipeline y registra su intento; ante una excepción inesperada, la registra y la propaga. */
    private Attempt runPair(DocumentPipeline pipeline, Prepared doc, String model, Phase phase, WorstCase worst,
            Path attemptsFile) {
        AtomicReference<DocumentType> extractionType = new AtomicReference<>();
        Attempt.Context context = new Attempt.Context(doc.document().id(), model, phase,
                clock.instant().truncatedTo(ChronoUnit.MILLIS), worst);
        PipelineResult result = null;
        try {
            result = pipeline.process(doc.pdf(), doc.document().id() + ".pdf", step -> {
                if (step instanceof ProcessingStep.Extraction extraction) {
                    extractionType.set(extraction.documentType());
                }
            });
            Attempt attempt = Attempt.from(result, context, extractionType.get());
            AttemptLog.append(attemptsFile, attempt);
            return attempt;
        } catch (RuntimeException | Error e) {
            try {
                AttemptLog.append(attemptsFile, Attempt.unexpected(context, result, extractionType.get()));
            } catch (RuntimeException | Error suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    private RunResult report(EvaluationCommand command, Path runDirectory) {
        Path fingerprintFile = runDirectory.resolve(RunFingerprint.FILE);
        if (!Files.exists(fingerprintFile)) {
            return refused("No existe la ejecución " + command.run() + " en la carpeta de salida");
        }
        try {
            Dataset dataset = DatasetReader.read(command.dataset());
            RunFingerprint fingerprint = RunFingerprint.fromJson(Json.parse(Files.readString(fingerprintFile)));
            List<Attempt> attempts = AttemptLog.read(runDirectory.resolve(AttemptLog.FILE)).attempts();
            writeReport(command, runDirectory, dataset, fingerprint, attempts);
        } catch (IOException | RuntimeException e) {
            return refused("No se puede recalcular el informe de " + command.run() + ": " + e.getMessage());
        }
        out.accept("Informe de " + command.run() + " recalculado sin llamar al LLM");
        return new RunResult(RunStatus.COMPLETED, "Informe recalculado", Optional.empty(), Optional.empty());
    }

    private void writeReport(EvaluationCommand command, Path runDirectory, Dataset dataset,
            RunFingerprint fingerprint, List<Attempt> attempts) {
        BigDecimal runSpent = attempts.stream().map(Attempt::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        EvaluationMetrics.Result result = EvaluationMetrics.compute(dataset, fingerprint.models(), attempts);
        ReportWriter.write(runDirectory, new ReportWriter.Report(command.run(), fingerprint, command.maxUsd(),
                runSpent, AttemptLog.totalSpent(command.out()), result));
    }

    private Plan plan(Phase phase, EvaluationCommand command, List<DatasetDocument> documents,
            Map<String, Prepared> prepared, List<Attempt> attempts, Map<String, TokenPrice> prices,
            TokenPrice classifierPrice, BigDecimal spent, ExtractorSettings settings, List<String> scannedWithoutOcr) {
        Map<String, Attempt> finals = finals(attempts);
        List<ModelPlan> models = new ArrayList<>();
        for (String model : MODELS) {
            TokenPrice price = prices.get(model);
            int pending = 0;
            BigDecimal pendingReference = BigDecimal.ZERO;
            BigDecimal worst = BigDecimal.ZERO;
            BigDecimal doneReference = BigDecimal.ZERO;
            BigDecimal doneActual = BigDecimal.ZERO;
            boolean priced = price != null && classifierPrice != null;
            for (DatasetDocument document : documents) {
                Prepared doc = prepared.get(document.id());
                Attempt done = finals.get(key(document.id(), model));
                if (done == null) {
                    pending++;
                }
                if (!priced) {
                    continue;
                }
                BigDecimal reference = CostEstimate.expectedReference(document.label().expectedType(), doc.chars(),
                        document.label().lineCount(), price, classifierPrice);
                if (done == null) {
                    pendingReference = pendingReference.add(reference);
                    worst = worst.add(CostEstimate.worstCase(doc.chars(), price, classifierPrice,
                            settings.maxTokens()).total());
                } else {
                    doneReference = doneReference.add(reference);
                    doneActual = doneActual.add(done.cost());
                }
            }
            models.add(priced
                    ? new ModelPlan(model, pending, CostEstimate.calibrated(pendingReference, doneActual,
                            doneReference), worst)
                    : new ModelPlan(model, pending, null, null));
        }
        return new Plan(phase, models, spent, command.maxUsd(), settings.configured(), scannedWithoutOcr,
                confirmCommand(command, phase));
    }

    private static String confirmCommand(EvaluationCommand command, Phase phase) {
        StringBuilder args = new StringBuilder("--run=").append(command.run()).append(" --phase=")
                .append(phaseName(phase)).append(" --confirm-spend");
        if (command.maxUsd().compareTo(EvaluationCommand.DEFAULT_MAX_USD) != 0) {
            args.append(" --max-usd=").append(command.maxUsd().toPlainString());
        }
        if (!command.dataset().equals(EvaluationCommand.DEFAULT_DATASET)) {
            args.append(" --dataset=").append(command.dataset());
        }
        if (!command.out().equals(EvaluationCommand.DEFAULT_OUT)) {
            args.append(" --out=").append(command.out());
        }
        return "./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments=\"" + args + "\"";
    }

    private void print(Plan plan, String title) {
        out.accept(title);
        BigDecimal expected = BigDecimal.ZERO;
        BigDecimal worst = BigDecimal.ZERO;
        for (ModelPlan model : plan.models()) {
            out.accept("  " + model.model() + ": " + model.pending() + " documentos pendientes, esperado "
                    + usd(model.expectedUsd()) + ", peor caso " + usd(model.worstCaseUsd()));
            if (model.expectedUsd() != null) {
                expected = expected.add(model.expectedUsd());
                worst = worst.add(model.worstCaseUsd());
            }
        }
        out.accept("  Total: esperado " + usd(expected) + ", peor caso " + usd(worst));
        out.accept("  Gasto acumulado de todas las ejecuciones: " + plan.totalSpentUsd().toPlainString()
                + " USD; tope: " + plan.capUsd().toPlainString() + " USD");
        out.accept(plan.keyConfigured() ? "  Clave del proveedor: configurada"
                : "  Clave del proveedor: no configurada (exporta ANTHROPIC_API_KEY en la shell de la orden)");
        out.accept(plan.scannedWithoutOcr().isEmpty() ? "  Escaneados: todos con OCR"
                : "  Escaneados sin OCR: " + String.join(", ", plan.scannedWithoutOcr()));
        out.accept("  Para confirmar: " + plan.confirmCommand());
    }

    private void printSpentByModel(List<Attempt> attempts) {
        for (String model : MODELS) {
            BigDecimal cost = attempts.stream().filter(a -> a.model().equals(model)).map(Attempt::cost)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            out.accept("  Gasto real de " + model + " en esta ejecución: " + cost.toPlainString() + " USD");
        }
    }

    private static String usd(BigDecimal value) {
        return value == null ? "sin precio" : ReportWriter.money(value) + " USD";
    }

    private static String describe(Attempt attempt) {
        return switch (attempt.kind()) {
            case COMPLETED -> attempt.outcome() + "/" + attempt.status();
            case REJECTED -> "REJECTED " + attempt.rejectionCode();
            case FAILED -> "FAILED en " + attempt.failureStage() + " por " + attempt.failureReason()
                    + (attempt.isFinal() ? "" : " (no definitivo)");
            case ERROR -> "ERROR";
        };
    }

    /** Último intento definitivo de cada par, por clave {@code docId|modelo}. */
    private static Map<String, Attempt> finals(List<Attempt> attempts) {
        Map<String, Attempt> finals = new HashMap<>();
        for (Attempt attempt : attempts) {
            if (attempt.isFinal()) {
                finals.put(key(attempt.docId(), attempt.model()), attempt);
            }
        }
        return finals;
    }

    private static String key(String docId, String model) {
        return docId + "|" + model;
    }

    private static String phaseName(Phase phase) {
        return phase.name().toLowerCase(java.util.Locale.ROOT);
    }

    private RunResult refused(String message) {
        out.accept("Rechazado: " + message);
        return new RunResult(RunStatus.REFUSED, message, Optional.empty(), Optional.empty());
    }

    private static byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo leer un PDF del dataset", e);
        }
    }
}
