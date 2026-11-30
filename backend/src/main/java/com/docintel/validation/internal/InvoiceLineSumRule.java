package com.docintel.validation.internal;

import com.docintel.extraction.InvoiceExtraction;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Si la factura tiene líneas, la suma de {@code lines[*].amount} debe ser igual a {@code taxableBase} (±0,01).
 * Entradas: {@code lines[0..n].amount}, {@code taxableBase}.
 */
public final class InvoiceLineSumRule implements ValidationRule<InvoiceExtraction> {

    @Override
    public List<Finding> apply(InvoiceExtraction invoice, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        if (invoice.lines().isEmpty()) {
            return List.of();
        }
        RuleInputs inputs = new RuleInputs();
        for (int i = 0; i < invoice.lines().size(); i++) {
            inputs.add("lines[" + i + "].amount", invoice.lines().get(i).amount());
        }
        inputs.add("taxableBase", invoice.taxableBase());
        if (!inputs.complete()) {
            return inputs.missingInputWarning(flaggedPaths).stream().toList();
        }
        BigDecimal sum = invoice.lines().stream()
                .map(line -> line.amount().value())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal taxableBase = invoice.taxableBase().value();
        if (RuleInputs.withinTolerance(sum, taxableBase)) {
            return List.of();
        }
        return List.of(Finding.of(FindingCode.SUMA_LINEAS_INCOHERENTE, "taxableBase",
                "La suma de las líneas (" + sum.toPlainString() + ") no coincide con la base imponible ("
                        + taxableBase.toPlainString() + ")"));
    }
}
