package com.docintel.extraction;

import java.util.List;
import java.util.Objects;

/** Decisión de enrutado de un documento a partir de su clasificación. */
public sealed interface RoutingDecision {

    /** Extraer el documento con el tipo resuelto ({@code INVOICE} o {@code DELIVERY_NOTE}). */
    record Extract(DocumentType type) implements RoutingDecision {
        public Extract {
            if (type == null || type == DocumentType.UNSUPPORTED) {
                throw new IllegalArgumentException("solo se extraen INVOICE o DELIVERY_NOTE: " + type);
            }
        }
    }

    /** El documento no es una factura ni un albarán. */
    record Unsupported(String reason) implements RoutingDecision {
        public Unsupported {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Clasificación ambigua: se conservan los candidatos y el motivo para quien revise. */
    record NeedsReview(List<DocumentType> candidates, String reason) implements RoutingDecision {
        public NeedsReview {
            candidates = List.copyOf(candidates);
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Decide exactamente una salida para la clasificación dada. */
    static RoutingDecision of(ClassificationResult classification) {
        Objects.requireNonNull(classification, "classification");
        if (classification.isAmbiguous()) {
            return new NeedsReview(classification.candidates(), classification.reason());
        }
        DocumentType type = classification.resolvedType().orElseThrow();
        return switch (type) {
            case INVOICE, DELIVERY_NOTE -> new Extract(type);
            case UNSUPPORTED -> new Unsupported(classification.reason());
        };
    }
}
