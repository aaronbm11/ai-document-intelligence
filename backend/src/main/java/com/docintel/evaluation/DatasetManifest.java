package com.docintel.evaluation;

import java.util.List;
import java.util.Objects;

/**
 * Manifiesto del dataset ({@code manifest.json}): versión, semilla y documentos en orden.
 */
public record DatasetManifest(String version, long seed, List<Entry> documents) {

    public DatasetManifest {
        Objects.requireNonNull(version, "version");
        documents = List.copyOf(documents);
    }

    /**
     * Documento del manifiesto.
     *
     * @param sha256 SHA-256 del PDF en hexadecimal en minúsculas
     */
    public record Entry(String id, String pdf, String label, String sha256, boolean pilot) {

        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(pdf, "pdf");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(sha256, "sha256");
        }
    }
}
