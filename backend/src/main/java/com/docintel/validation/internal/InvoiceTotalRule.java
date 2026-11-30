package com.docintel.validation.internal;

import com.docintel.extraction.InvoiceExtraction;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code taxableBase + Σ taxBreakdown[*].amount − withholding.amount} debe ser igual a {@code total} (±0,01).
 * Entradas: {@code taxableBase}, {@code taxBreakdown[0..n].amount}, {@code withholding.amount} (solo si la retención
 * tiene algún campo con valor) y {@code total}. Un desglose vacío suma 0 y una retención vacía resta 0.
 */
public final class InvoiceTotalRule implements ValidationRule<InvoiceExtraction> {

    @Override
    public List<Finding> apply(InvoiceExtraction invoice, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        InvoiceExtraction.Withholding withholding = invoice.withholding();
        boolean hasWithholding = withholding.base().isPresent() || withholding.rate().isPresent()
                || withholding.amount().isPresent();

        RuleInputs inputs = new RuleInputs().add("taxableBase", invoice.taxableBase());
        for (int i = 0; i < invoice.taxBreakdown().size(); i++) {
            inputs.add("taxBreakdown[" + i + "].amount", invoice.taxBreakdown().get(i).amount());
        }
        if (hasWithholding) {
            inputs.add("withholding.amount", withholding.amount());
        }
        inputs.add("total", invoice.total());
        if (!inputs.complete()) {
            return inputs.missingInputWarning(flaggedPaths).stream().toList();
        }

        BigDecimal expected = invoice.taxBreakdown().stream()
                .map(tax -> tax.amount().value())
                .reduce(invoice.taxableBase().value(), BigDecimal::add);
        if (hasWithholding) {
            expected = expected.subtract(withholding.amount().value());
        }
        BigDecimal total = invoice.total().value();
        if (RuleInputs.withinTolerance(expected, total)) {
            return List.of();
        }
        return List.of(Finding.of(FindingCode.TOTAL_INCOHERENTE, "total",
                "El total (" + total.toPlainString() + ") no coincide con base + IVA − IRPF ("
                        + expected.toPlainString() + ")"));
    }
}
