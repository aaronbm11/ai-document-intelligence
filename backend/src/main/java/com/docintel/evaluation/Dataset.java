package com.docintel.evaluation;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Dataset cargado: manifiesto, SHA-256 del fichero {@code manifest.json} y documentos en el orden del manifiesto.
 */
public record Dataset(DatasetManifest manifest, String manifestSha256, List<DatasetDocument> documents) {

    public Dataset {
        Objects.requireNonNull(manifest, "manifest");
        Objects.requireNonNull(manifestSha256, "manifestSha256");
        documents = List.copyOf(documents);
    }

    public Optional<DatasetDocument> document(String id) {
        return documents.stream().filter(document -> document.id().equals(id)).findFirst();
    }
}
