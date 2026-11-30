package com.docintel.extraction;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Aplica la decisión de enrutado: solo invoca al extractor cuando la decisión es {@code Extract}. */
public final class ExtractionService {

    private final DocumentExtractor extractor;

    public ExtractionService(DocumentExtractor extractor) {
        this.extractor = Objects.requireNonNull(extractor, "extractor");
    }

    public ExtractionOutcome process(ClassificationResult classification, Map<Integer, String> pageTexts) {
        RoutingDecision decision = RoutingDecision.of(classification);
        return switch (decision) {
            case RoutingDecision.Extract extract -> {
                ExtractionResult result = extractor.extract(extract.type(), pageTexts);
                if (result == null || result.type() != extract.type()) {
                    throw new IllegalStateException("el extractor devolvió un resultado de tipo "
                            + (result == null ? null : result.type()) + " para una petición " + extract.type());
                }
                yield new ExtractionOutcome(decision, Optional.of(result));
            }
            case RoutingDecision.Unsupported unsupported -> new ExtractionOutcome(decision, Optional.empty());
            case RoutingDecision.NeedsReview needsReview -> new ExtractionOutcome(decision, Optional.empty());
        };
    }
}
