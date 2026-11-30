package com.docintel.extraction;

import java.util.Objects;
import java.util.Optional;

/** Resultado de procesar un documento: la decisión de enrutado y, solo con {@code Extract}, el resultado de extracción. */
public record ExtractionOutcome(RoutingDecision decision, Optional<ExtractionResult> extraction) {

    public ExtractionOutcome {
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(extraction, "extraction");
        if (extraction.isPresent() != (decision instanceof RoutingDecision.Extract)) {
            throw new IllegalArgumentException("solo la decisión Extract lleva resultado de extracción");
        }
    }
}
