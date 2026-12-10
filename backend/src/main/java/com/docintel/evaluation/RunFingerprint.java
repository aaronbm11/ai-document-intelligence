package com.docintel.evaluation;

import com.docintel.extraction.ExtractorSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Huella de una ejecución ({@code run.json}): lo que tiene que ser igual para que los resultados se puedan mezclar al
 * reanudar. Reanudar con otra huella se rechaza.
 */
public record RunFingerprint(
        String datasetVersion,
        String manifestSha256,
        List<String> models,
        String classifierModel,
        String provider,
        String effort,
        int maxTokens,
        int maxRetries,
        long timeoutSeconds,
        String invoicePromptVersion,
        String deliveryNotePromptVersion,
        String promptsSha256) {

    public static final String FILE = "run.json";

    public RunFingerprint {
        Objects.requireNonNull(datasetVersion, "datasetVersion");
        Objects.requireNonNull(manifestSha256, "manifestSha256");
        models = List.copyOf(models);
        Objects.requireNonNull(classifierModel, "classifierModel");
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(effort, "effort");
        Objects.requireNonNull(invoicePromptVersion, "invoicePromptVersion");
        Objects.requireNonNull(deliveryNotePromptVersion, "deliveryNotePromptVersion");
        Objects.requireNonNull(promptsSha256, "promptsSha256");
    }

    /** Huella de un dataset, unos modelos, el modelo del clasificador y los ajustes de la fábrica. */
    public static RunFingerprint of(Dataset dataset, List<String> models, String classifierModel,
            ExtractorSettings settings) {
        return new RunFingerprint(dataset.manifest().version(), dataset.manifestSha256(), models, classifierModel,
                settings.provider(), settings.effort(), settings.maxTokens(), settings.maxRetries(),
                settings.timeout().toSeconds(), settings.invoicePromptVersion(), settings.deliveryNotePromptVersion(),
                settings.promptsSha256());
    }

    /** Nombres de los componentes que cambian respecto de otra huella, en orden. */
    public List<String> differences(RunFingerprint other) {
        List<String> names = new ArrayList<>();
        for (var component : RunFingerprint.class.getRecordComponents()) {
            try {
                if (!Objects.equals(component.getAccessor().invoke(this), component.getAccessor().invoke(other))) {
                    names.add(component.getName());
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return names;
    }

    public ObjectNode toJson() {
        ObjectNode node = Json.object();
        node.put("datasetVersion", datasetVersion);
        node.put("manifestSha256", manifestSha256);
        ArrayNode list = node.putArray("models");
        models.forEach(list::add);
        node.put("classifierModel", classifierModel);
        node.put("provider", provider);
        node.put("effort", effort);
        node.put("maxTokens", maxTokens);
        node.put("maxRetries", maxRetries);
        node.put("timeoutSeconds", timeoutSeconds);
        node.put("invoicePromptVersion", invoicePromptVersion);
        node.put("deliveryNotePromptVersion", deliveryNotePromptVersion);
        node.put("promptsSha256", promptsSha256);
        return node;
    }

    private static final List<String> KEYS = List.of("datasetVersion", "manifestSha256", "models", "classifierModel",
            "provider", "effort", "maxTokens", "maxRetries", "timeoutSeconds", "invoicePromptVersion",
            "deliveryNotePromptVersion", "promptsSha256");

    /**
     * Lee una huella.
     *
     * @throws IllegalArgumentException si no tiene la forma de {@code run.json}
     */
    public static RunFingerprint fromJson(JsonNode node) {
        String w = FILE;
        Json.requireObject(node, w, Set.copyOf(KEYS));
        Json.requireKeys(node, w, KEYS);
        List<String> models = new ArrayList<>();
        for (JsonNode model : Json.list(node, "models", w)) {
            models.add(model.stringValue());
        }
        return new RunFingerprint(Json.text(node, "datasetVersion", w), Json.text(node, "manifestSha256", w), models,
                Json.text(node, "classifierModel", w), Json.text(node, "provider", w), Json.text(node, "effort", w),
                (int) Json.integer(node, "maxTokens", w), (int) Json.integer(node, "maxRetries", w),
                Json.integer(node, "timeoutSeconds", w), Json.text(node, "invoicePromptVersion", w),
                Json.text(node, "deliveryNotePromptVersion", w), Json.text(node, "promptsSha256", w));
    }
}
