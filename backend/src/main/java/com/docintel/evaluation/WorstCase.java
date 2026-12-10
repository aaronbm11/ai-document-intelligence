package com.docintel.evaluation;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Coste en el peor caso de un par (documento, modelo), separado en la parte de la clasificación y la de la extracción.
 */
public record WorstCase(BigDecimal classification, BigDecimal extraction) {

    public WorstCase {
        Objects.requireNonNull(classification, "classification");
        Objects.requireNonNull(extraction, "extraction");
    }

    public BigDecimal total() {
        return classification.add(extraction);
    }
}
