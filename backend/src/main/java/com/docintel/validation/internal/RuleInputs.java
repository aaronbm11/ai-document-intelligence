package com.docintel.validation.internal;

import com.docintel.extraction.ExtractedField;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;

/**
 * Entradas ordenadas de una regla de coherencia. Si falta alguna, la regla no se evalúa y emite como mucho un
 * {@code REGLA_NO_EVALUABLE} en la primera entrada ausente que no esté ya señalada.
 */
final class RuleInputs {

    static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    private final SequencedMap<String, ExtractedField<?>> inputs = new LinkedHashMap<>();

    RuleInputs add(String path, ExtractedField<?> field) {
        inputs.put(path, field);
        return this;
    }

    boolean complete() {
        return inputs.values().stream().allMatch(ExtractedField::isPresent);
    }

    /** Aviso en la primera entrada ausente no señalada; vacío si no falta ninguna o todas las ausentes están señaladas. */
    Optional<Finding> missingInputWarning(Set<String> flaggedPaths) {
        return inputs.entrySet().stream()
                .filter(entry -> !entry.getValue().isPresent() && !flaggedPaths.contains(entry.getKey()))
                .findFirst()
                .map(entry -> Finding.of(FindingCode.REGLA_NO_EVALUABLE, entry.getKey(),
                        "No se puede comprobar la coherencia: falta este dato"));
    }

    /** Igualdad con tolerancia de ±0,01 inclusive; nunca {@code equals}, que compara la escala. */
    static boolean withinTolerance(BigDecimal expected, BigDecimal actual) {
        return expected.subtract(actual).abs().compareTo(TOLERANCE) <= 0;
    }
}
