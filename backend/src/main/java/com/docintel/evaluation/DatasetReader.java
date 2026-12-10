package com.docintel.evaluation;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionResult;
import com.docintel.validation.FindingCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Carga el dataset de una carpeta: {@code manifest.json}, cada etiqueta y cada PDF, comprobando el SHA-256 de cada PDF
 * y la coherencia interna de cada etiqueta. Sin dependencias de Spring.
 */
public final class DatasetReader {

    static final String MANIFEST = "manifest.json";
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern FILE_NAME = Pattern.compile("^[a-z0-9][a-z0-9.-]*$");
    private static final List<String> LABEL_KEYS = List.of("id", "expectedType", "pageCount", "scanned", "layout",
            "tags", "expectedDecision", "expectedFindings", "extraction");

    private DatasetReader() {}

    /**
     * Carga el dataset.
     *
     * @throws IllegalStateException si falta un fichero o un SHA-256 no coincide (el mensaje nombra el id), o si no se
     *     puede leer el manifiesto
     * @throws IllegalArgumentException si el manifiesto o una etiqueta no son válidos (el mensaje nombra el id)
     */
    public static Dataset read(Path directory) {
        Path manifestFile = directory.resolve(MANIFEST);
        byte[] manifestBytes;
        try {
            manifestBytes = Files.readAllBytes(manifestFile);
        } catch (IOException e) {
            throw new IllegalStateException("no se puede leer el manifiesto del dataset (" + MANIFEST + ")");
        }
        DatasetManifest manifest = readManifest(new String(manifestBytes, StandardCharsets.UTF_8));
        List<DatasetDocument> documents = new ArrayList<>();
        for (DatasetManifest.Entry entry : manifest.documents()) {
            Path pdf = directory.resolve(entry.pdf());
            Path labelFile = directory.resolve(entry.label());
            if (!Files.isRegularFile(pdf)) {
                throw new IllegalStateException("falta el PDF del documento " + entry.id() + ": " + entry.pdf());
            }
            if (!Files.isRegularFile(labelFile)) {
                throw new IllegalStateException("falta la etiqueta del documento " + entry.id() + ": " + entry.label());
            }
            try {
                if (!Hashing.sha256(Files.readAllBytes(pdf)).equals(entry.sha256())) {
                    throw new IllegalStateException("el SHA-256 del PDF del documento " + entry.id()
                            + " no coincide con el manifiesto");
                }
                DatasetLabel label = readLabel(Files.readString(labelFile, StandardCharsets.UTF_8));
                if (!label.id().equals(entry.id())) {
                    throw new IllegalArgumentException("la etiqueta " + entry.label() + " tiene el id " + label.id()
                            + " y el manifiesto dice " + entry.id());
                }
                documents.add(new DatasetDocument(label, entry.pilot(), pdf));
            } catch (IOException e) {
                throw new IllegalStateException("no se puede leer el documento " + entry.id());
            }
        }
        return new Dataset(manifest, Hashing.sha256(manifestBytes), documents);
    }

    /**
     * Lee el manifiesto.
     *
     * @throws IllegalArgumentException si no es válido
     */
    static DatasetManifest readManifest(String text) {
        JsonNode root = Json.parse(text);
        String w = "manifest";
        Json.requireObject(root, w, Set.of("version", "seed", "documents"));
        Json.requireKeys(root, w, List.of("version", "seed", "documents"));
        List<DatasetManifest.Entry> entries = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode node : Json.list(root, "documents", w)) {
            String where = w + ".documents[" + entries.size() + "]";
            List<String> keys = List.of("id", "pdf", "label", "sha256", "pilot");
            Json.requireObject(node, where, Set.copyOf(keys));
            Json.requireKeys(node, where, keys);
            String id = Json.text(node, "id", where);
            String pdf = Json.text(node, "pdf", where);
            String label = Json.text(node, "label", where);
            String sha256 = Json.text(node, "sha256", where);
            if (!FILE_NAME.matcher(id).matches() || !FILE_NAME.matcher(pdf).matches()
                    || !FILE_NAME.matcher(label).matches()) {
                throw new IllegalArgumentException("id o fichero no válido en el manifiesto: " + id);
            }
            if (!SHA256.matcher(sha256).matches()) {
                throw new IllegalArgumentException("sha256 no válido en el manifiesto para " + id);
            }
            if (!ids.add(id)) {
                throw new IllegalArgumentException("id repetido en el manifiesto: " + id);
            }
            entries.add(new DatasetManifest.Entry(id, pdf, label, sha256, Json.bool(node, "pilot", where)));
        }
        return new DatasetManifest(Json.text(root, "version", w), Json.integer(root, "seed", w), entries);
    }

    /**
     * Lee una etiqueta y comprueba su coherencia interna.
     *
     * @throws IllegalArgumentException si no es válida; si se conoce el id, el mensaje lo nombra
     */
    public static DatasetLabel readLabel(String text) {
        JsonNode root = Json.parse(text);
        String id = root.isObject() && root.path("id").isString() ? root.get("id").stringValue() : "?";
        try {
            return parseLabel(root);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("etiqueta " + id + ": " + e.getMessage());
        }
    }

    private static DatasetLabel parseLabel(JsonNode root) {
        String w = "etiqueta";
        Json.requireObject(root, w, Set.copyOf(LABEL_KEYS));
        Json.requireKeys(root, w, LABEL_KEYS);
        String id = Json.text(root, "id", w);
        DocumentType type = DocumentType.fromText(Json.text(root, "expectedType", w));
        long pageCount = Json.integer(root, "pageCount", w);
        if (pageCount < 1 || pageCount > 50) {
            throw new IllegalArgumentException("pageCount debe estar entre 1 y 50: " + pageCount);
        }
        List<String> tags = new ArrayList<>();
        for (JsonNode tag : Json.list(root, "tags", w)) {
            if (!tag.isString()) {
                throw new IllegalArgumentException("tags solo admite textos");
            }
            tags.add(tag.stringValue());
        }
        ExpectedDecision decision = ExpectedDecision.valueOf(Json.text(root, "expectedDecision", w));
        List<ExpectedFinding> findings = new ArrayList<>();
        for (JsonNode node : Json.list(root, "expectedFindings", w)) {
            String where = w + ".expectedFindings[" + findings.size() + "]";
            Json.requireObject(node, where, Set.of("code", "path"));
            Json.requireKeys(node, where, List.of("code", "path"));
            findings.add(new ExpectedFinding(FindingCode.valueOf(Json.text(node, "code", where)),
                    Json.text(node, "path", where)));
        }
        JsonNode rawExtraction = root.get("extraction");
        Optional<ExtractionResult> extraction = rawExtraction.isNull()
                ? Optional.empty()
                : Optional.of(ExtractionJson.read(type == DocumentType.UNSUPPORTED ? DocumentType.INVOICE : type,
                        rawExtraction));
        checkCoherence(type, decision, findings, extraction);
        return new DatasetLabel(id, type, (int) pageCount, Json.bool(root, "scanned", w), Json.text(root, "layout", w),
                tags, decision, findings, extraction);
    }

    private static void checkCoherence(DocumentType type, ExpectedDecision decision, List<ExpectedFinding> findings,
            Optional<ExtractionResult> extraction) {
        if (type == DocumentType.UNSUPPORTED) {
            if (extraction.isPresent() || decision != ExpectedDecision.UNSUPPORTED || !findings.isEmpty()) {
                throw new IllegalArgumentException("un documento UNSUPPORTED debe tener extraction null, decisión"
                        + " UNSUPPORTED y ningún hallazgo esperado");
            }
            return;
        }
        if (extraction.isEmpty() || extraction.get().type() != type) {
            throw new IllegalArgumentException("un documento " + type + " debe tener una extracción de su tipo");
        }
        switch (decision) {
            case VALID -> {
                if (!findings.isEmpty()) {
                    throw new IllegalArgumentException("una etiqueta VALID no puede tener hallazgos esperados");
                }
            }
            case NEEDS_REVIEW -> {
                if (findings.isEmpty()) {
                    throw new IllegalArgumentException("una etiqueta NEEDS_REVIEW debe tener hallazgos esperados");
                }
            }
            case UNSUPPORTED -> throw new IllegalArgumentException(
                    "solo un documento UNSUPPORTED puede esperar la decisión UNSUPPORTED");
        }
    }

    /** JSON de una etiqueta, en el orden de claves del formato (lo usa el generador del dataset). */
    public static String writeLabel(DatasetLabel label) {
        var root = Json.object();
        root.put("id", label.id());
        root.put("expectedType", label.expectedType().name());
        root.put("pageCount", label.pageCount());
        root.put("scanned", label.scanned());
        root.put("layout", label.layout());
        var tags = root.putArray("tags");
        label.tags().forEach(tags::add);
        root.put("expectedDecision", label.expectedDecision().name());
        var findings = root.putArray("expectedFindings");
        for (ExpectedFinding finding : label.expectedFindings()) {
            var node = findings.addObject();
            node.put("code", finding.code().name());
            node.put("path", finding.path());
        }
        if (label.extraction().isPresent()) {
            root.set("extraction", ExtractionJson.write(label.extraction().get()));
        } else {
            root.putNull("extraction");
        }
        return Json.pretty(root);
    }

    /** JSON del manifiesto, en el orden de claves del formato (lo usa el generador del dataset). */
    public static String writeManifest(DatasetManifest manifest) {
        var root = Json.object();
        root.put("version", manifest.version());
        root.put("seed", manifest.seed());
        var documents = root.putArray("documents");
        for (DatasetManifest.Entry entry : manifest.documents()) {
            var node = documents.addObject();
            node.put("id", entry.id());
            node.put("pdf", entry.pdf());
            node.put("label", entry.label());
            node.put("sha256", entry.sha256());
            node.put("pilot", entry.pilot());
        }
        return Json.pretty(root);
    }
}
