package com.docintel.evaluation;

import com.docintel.extraction.ExtractionResult;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Etiquetas del dataset del repositorio ({@code ../evaluation/dataset/v1}), solo para leerlas. */
final class RepoLabels {

    static final Path DATASET = Path.of("..", "evaluation", "dataset", "v1");

    private RepoLabels() {}

    static DatasetLabel label(String id) {
        try {
            return DatasetReader.readLabel(Files.readString(DATASET.resolve(id + ".json")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static ExtractionResult extraction(String id) {
        return label(id).extraction().orElseThrow();
    }
}
