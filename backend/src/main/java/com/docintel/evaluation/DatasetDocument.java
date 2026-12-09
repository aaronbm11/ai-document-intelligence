package com.docintel.evaluation;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Documento del dataset cargado: su etiqueta (con la extracción esperada ya cargada), si es de la piloto y su PDF.
 */
public record DatasetDocument(DatasetLabel label, boolean pilot, Path pdf) {

    public DatasetDocument {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(pdf, "pdf");
    }

    public String id() {
        return label.id();
    }
}
