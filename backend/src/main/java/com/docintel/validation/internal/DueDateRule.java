package com.docintel.validation.internal;

import com.docintel.extraction.InvoiceExtraction;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Si la factura tiene {@code issueDate} y {@code dueDate}, el vencimiento debe ser igual o posterior a la emisión. */
public final class DueDateRule implements ValidationRule<InvoiceExtraction> {

    @Override
    public List<Finding> apply(InvoiceExtraction invoice, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        if (!invoice.issueDate().isPresent() || !invoice.dueDate().isPresent()
                || !invoice.dueDate().value().isBefore(invoice.issueDate().value())) {
            return List.of();
        }
        return List.of(Finding.of(FindingCode.VENCIMIENTO_ANTERIOR_A_EMISION, "dueDate",
                "El vencimiento (" + invoice.dueDate().value() + ") es anterior a la emisión ("
                        + invoice.issueDate().value() + ")"));
    }
}
