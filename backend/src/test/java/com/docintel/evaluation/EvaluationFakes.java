package com.docintel.evaluation;

import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.ClassifierOutput;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentExtractorFactory;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.ExtractorSettings;
import com.docintel.extraction.LlmModel;
import com.docintel.extraction.TokenPrice;
import com.docintel.processing.FakeOcrEngine;
import com.docintel.processing.PdfProcessingOutcome;
import com.docintel.processing.PdfTextExtractor;
import com.docintel.processing.ProcessingProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * «El ejecutor de prueba» y «el dataset de prueba» de la spec: un {@link PdfTextExtractor} real con un OCR falso que
 * responde {@code UNAVAILABLE}, un clasificador falso y una fábrica falsa, y copias del dataset del repositorio.
 */
final class EvaluationFakes {

    static final String HAIKU = "claude-haiku-5-5";
    static final String SONNET = "claude-sonnet-5-5";
    static final String OPUS = "claude-opus-5-5";
    static final Map<String, Long> LATENCY = Map.of(HAIKU, 2000L, SONNET, 4000L, OPUS, 8000L);
    static final Map<String, String> COST = Map.of(HAIKU, "0.0009", SONNET, "0.018", OPUS, "0.036");
    static final ExtractionMetadata CLASSIFICATION_METADATA = new ExtractionMetadata("anthropic", HAIKU,
            "classification/v1", 1100, 100, 900, new BigDecimal("0.00016"));

    private EvaluationFakes() {}

    /** Copia en {@code target} los documentos dados del dataset del repositorio, con el manifiesto ajustado. */
    static Path copyDataset(Path target, String... ids) {
        try {
            Files.createDirectories(target);
            DatasetManifest manifest = DatasetReader.readManifest(
                    Files.readString(RepoLabels.DATASET.resolve("manifest.json")));
            List<DatasetManifest.Entry> entries = new ArrayList<>();
            for (String id : ids) {
                DatasetManifest.Entry entry = manifest.documents().stream().filter(e -> e.id().equals(id))
                        .findFirst().orElseThrow();
                entries.add(entry);
                Files.copy(RepoLabels.DATASET.resolve(entry.pdf()), target.resolve(entry.pdf()));
                Files.copy(RepoLabels.DATASET.resolve(entry.label()), target.resolve(entry.label()));
            }
            Files.writeString(target.resolve("manifest.json"), DatasetReader.writeManifest(
                    new DatasetManifest(manifest.version(), manifest.seed(), entries)));
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** El dataset de prueba: {@code inv-02}, {@code dn-01} y {@code uns-01}. */
    static Path testDataset(Path target) {
        return copyDataset(target, "inv-02", "dn-01", "uns-01");
    }

    static PdfTextExtractor pdfTextExtractor() {
        return new PdfTextExtractor(ProcessingProperties.defaults(), new FakeOcrEngine());
    }

    /** Texto por página de cada documento del dataset, tal como lo da el {@link PdfTextExtractor} de prueba. */
    static Map<String, Map<Integer, String>> texts(Path dataset) {
        Map<String, Map<Integer, String>> texts = new LinkedHashMap<>();
        for (DatasetDocument document : DatasetReader.read(dataset).documents()) {
            try {
                PdfProcessingOutcome outcome = pdfTextExtractor().process(Files.readAllBytes(document.pdf()), "x.pdf");
                texts.put(document.id(), ((PdfProcessingOutcome.Processed) outcome).document().pageTexts());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return texts;
    }

    /** Busca el documento por el comienzo del texto de su primera página. */
    static String identify(Map<String, Map<Integer, String>> texts, Map<Integer, String> request) {
        String first = request.get(1);
        String prefix = first.substring(0, Math.min(200, first.length()));
        return texts.entrySet().stream().filter(e -> e.getValue().get(1).startsWith(prefix)).map(Map.Entry::getKey)
                .findFirst().orElseThrow(() -> new AssertionError("documento desconocido"));
    }

    /** Clasificador falso: devuelve el tipo esperado del documento con los metadatos de clasificación. */
    static final class FakeClassifier implements DocumentClassifier {

        private final Map<String, Map<Integer, String>> texts;
        private final Map<String, DocumentType> expected = new HashMap<>();
        final List<String> invocations = new ArrayList<>();
        Supplier<RuntimeException> failure;
        Optional<LlmModel> model = Optional.of(new LlmModel("anthropic", HAIKU));

        FakeClassifier(Path dataset) {
            this.texts = texts(dataset);
            for (DatasetDocument document : DatasetReader.read(dataset).documents()) {
                expected.put(document.id(), document.label().expectedType());
            }
        }

        @Override
        public ClassifierOutput classify(Map<Integer, String> pageTexts) {
            String id = identify(texts, pageTexts);
            invocations.add(id);
            if (failure != null) {
                throw failure.get();
            }
            return new ClassifierOutput(new ClassificationResult(List.of(expected.get(id)), "Motivo de prueba"),
                    Optional.of(CLASSIFICATION_METADATA));
        }

        @Override
        public Optional<LlmModel> model() {
            return model;
        }
    }

    /** Invocación de un extractor falso. */
    record Extraction(String docId, String model, Map<Integer, String> pageTexts) {}

    /** Fábrica falsa: extractores que devuelven la extracción de la etiqueta con metadatos por modelo. */
    static final class FakeFactory implements DocumentExtractorFactory {

        private final Map<String, Map<Integer, String>> texts;
        private final Map<String, ExtractionResult> labels = new HashMap<>();
        final List<String> forModel = new ArrayList<>();
        final List<Extraction> extractions = new ArrayList<>();
        final Map<String, Supplier<RuntimeException>> failures = new HashMap<>();
        final Map<String, TokenPrice> prices = new HashMap<>(Map.of(
                OPUS, new TokenPrice(new BigDecimal("4"), new BigDecimal("20")),
                SONNET, new TokenPrice(new BigDecimal("2"), new BigDecimal("10")),
                HAIKU, new TokenPrice(new BigDecimal("0.10"), new BigDecimal("0.50"))));
        ExtractorSettings settings = settings(true, 0, "v1");

        FakeFactory(Path dataset) {
            this.texts = texts(dataset);
            for (DatasetDocument document : DatasetReader.read(dataset).documents()) {
                document.label().extraction().ifPresent(extraction -> labels.put(document.id(), extraction));
            }
        }

        static ExtractorSettings settings(boolean configured, int maxRetries, String invoicePromptVersion) {
            return new ExtractorSettings("anthropic", configured, "low", 16_000, maxRetries,
                    Duration.ofSeconds(600), invoicePromptVersion, "v1", "0".repeat(64));
        }

        /** Hace fallar el extractor de un modelo con un documento. */
        void fail(String docId, String model, Supplier<RuntimeException> failure) {
            failures.put(docId + "|" + model, failure);
        }

        static ExtractionMetadata metadata(String model) {
            return new ExtractionMetadata("anthropic", model, "v1", 3000, 1200, LATENCY.get(model),
                    new BigDecimal(COST.get(model)));
        }

        @Override
        public DocumentExtractor forModel(String model) {
            forModel.add(model);
            return new DocumentExtractor() {
                @Override
                public ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts) {
                    String id = identify(texts, pageTexts);
                    extractions.add(new Extraction(id, model, Map.copyOf(pageTexts)));
                    Supplier<RuntimeException> failure = failures.get(id + "|" + model);
                    if (failure != null) {
                        throw failure.get();
                    }
                    return labels.get(id).withMetadata(metadata(model));
                }

                @Override
                public Optional<LlmModel> model() {
                    return Optional.of(new LlmModel("anthropic", model));
                }
            };
        }

        @Override
        public ExtractorSettings settings() {
            return settings;
        }

        @Override
        public Optional<TokenPrice> price(String model) {
            return Optional.ofNullable(prices.get(model));
        }

        @Override
        public void close() {}

        List<String> extractionOrder() {
            return extractions.stream().map(e -> e.docId() + " " + e.model()).toList();
        }
    }

    /** El ejecutor de prueba sobre un dataset, con la salida guardada en {@code output}. */
    static final class Fixture {

        final Path dataset;
        final Path out;
        final FakeClassifier classifier;
        final FakeFactory factory;
        final List<String> output = new ArrayList<>();
        final EvaluationRunner runner;

        Fixture(Path dataset, Path out) {
            this.dataset = dataset;
            this.out = out;
            this.classifier = new FakeClassifier(dataset);
            this.factory = new FakeFactory(dataset);
            this.runner = new EvaluationRunner(pdfTextExtractor(), classifier, factory,
                    Clock.fixed(Instant.parse("2026-12-10T09:00:00.123456Z"), ZoneOffset.UTC), output::add);
        }

        EvaluationRunner.RunResult run(String... args) {
            List<String> all = new ArrayList<>(List.of(args));
            all.add("--dataset=" + dataset);
            all.add("--out=" + out);
            return runner.run(EvaluationCommand.parse(all));
        }

        Path runDirectory(String id) {
            return out.resolve(id);
        }

        List<Attempt> attempts(String id) {
            return AttemptLog.read(runDirectory(id).resolve(AttemptLog.FILE)).attempts();
        }

        String outputText() {
            return String.join("\n", output);
        }
    }
}
