package com.docintel.validation.internal;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Si el albarán es valorado y tiene {@code total}, la suma de {@code lines[*].amount} debe ser igual al total
 * (±0,01). Entradas: {@code lines[0..n].amount}, {@code total}. Un albarán valorado sin total no evalúa la regla.
 */
public final class DeliveryNoteValuedTotalRule implements ValidationRule<DeliveryNoteExtraction> {

    @Override
    public List<Finding> apply(DeliveryNoteExtraction note, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        if (!note.isValued() || !note.total().isPresent()) {
            return List.of();
        }
        RuleInputs inputs = new RuleInputs();
        for (int i = 0; i < note.lines().size(); i++) {
            inputs.add("lines[" + i + "].amount", note.lines().get(i).amount());
        }
        inputs.add("total", note.total());
        if (!inputs.complete()) {
            return inputs.missingInputWarning(flaggedPaths).stream().toList();
        }
        BigDecimal sum = note.lines().stream()
                .map(line -> line.amount().value())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal total = note.total().value();
        if (RuleInputs.withinTolerance(sum, total)) {
            return List.of();
        }
        return List.of(Finding.of(FindingCode.SUMA_LINEAS_INCOHERENTE, "total",
                "La suma de las líneas (" + sum.toPlainString() + ") no coincide con el total ("
                        + total.toPlainString() + ")"));
    }
}
