package com.docintel.review;

import com.docintel.extraction.ExtractionResult;
import com.docintel.validation.ValidationReport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que se guarda de la revisión de un documento: los datos originales, el estado y la lista de acciones. Los datos
 * actuales no están aquí: los calcula {@link ReviewService}.
 *
 * @param id id del documento
 * @param extraction extracción original, si la hay
 * @param validation validación original; está si, y solo si, hay extracción
 * @param pageTexts texto por página, para volver a validar
 * @param status estado de revisión
 * @param version número de acciones hechas
 * @param history acciones, en orden, con las versiones de 1 a {@code version}
 */
public record ReviewRecord(UUID id, Optional<ExtractionResult> extraction, Optional<ValidationReport> validation,
        Map<Integer, String> pageTexts, ReviewStatus status, int version, List<ReviewAction> history) {

    public ReviewRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(extraction, "extraction");
        Objects.requireNonNull(validation, "validation");
        Objects.requireNonNull(status, "status");
        pageTexts = Map.copyOf(pageTexts);
        history = List.copyOf(history);
        if (extraction.isPresent() != validation.isPresent()) {
            throw new IllegalArgumentException("la extracción y la validación van juntas");
        }
        if (version != history.size()) {
            throw new IllegalArgumentException("la versión (" + version + ") no es el número de acciones ("
                    + history.size() + ")");
        }
        for (int i = 0; i < history.size(); i++) {
            if (history.get(i).version() != i + 1) {
                throw new IllegalArgumentException("el historial no está en orden de versión");
            }
        }
    }

    /** Copia con una acción más al final del historial y el estado que deja. */
    public ReviewRecord with(ReviewAction action, ReviewStatus newStatus) {
        List<ReviewAction> actions = new ArrayList<>(history);
        actions.add(action);
        return new ReviewRecord(id, extraction, validation, pageTexts, newStatus, version + 1, actions);
    }
}
