package com.docintel.validation.internal;

import com.docintel.extraction.InvoiceExtraction;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * En cada entrada de {@code taxBreakdown}, {@code amount} debe ser igual a {@code base × rate / 100} (±0,01), sin
 * redondear antes de comparar. Entradas: {@code taxBreakdown[i].base}, {@code .rate}, {@code .amount}.
 */
public final class VatAmountRule implements ValidationRule<InvoiceExtraction> {

    @Override
    public List<Finding> apply(InvoiceExtraction invoice, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        List<Finding> findings = new ArrayList<>();
        for (int i = 0; i < invoice.taxBreakdown().size(); i++) {
            InvoiceExtraction.TaxEntry tax = invoice.taxBreakdown().get(i);
            String prefix = "taxBreakdown[" + i + "].";
            RuleInputs inputs = new RuleInputs()
                    .add(prefix + "base", tax.base())
                    .add(prefix + "rate", tax.rate())
                    .add(prefix + "amount", tax.amount());
            if (!inputs.complete()) {
                inputs.missingInputWarning(flaggedPaths).ifPresent(findings::add);
                continue;
            }
            // Dividir entre 100 es exacto: se desplaza la coma decimal dos posiciones.
            BigDecimal expected = tax.base().value().multiply(tax.rate().value()).movePointLeft(2);
            BigDecimal amount = tax.amount().value();
            if (!RuleInputs.withinTolerance(expected, amount)) {
                findings.add(Finding.of(FindingCode.CUOTA_IVA_INCOHERENTE, prefix + "amount",
                        "La cuota (" + amount.toPlainString() + ") no coincide con base × tipo / 100 ("
                                + expected.toPlainString() + ")"));
            }
        }
        return findings;
    }
}
