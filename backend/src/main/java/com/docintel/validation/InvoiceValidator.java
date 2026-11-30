package com.docintel.validation;

import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.validation.internal.DueDateRule;
import com.docintel.validation.internal.FormatIssueRule;
import com.docintel.validation.internal.InvoiceLineSumRule;
import com.docintel.validation.internal.InvoiceTotalRule;
import com.docintel.validation.internal.QuoteSupportRule;
import com.docintel.validation.internal.RequiredFieldsRule;
import com.docintel.validation.internal.RulePipeline;
import com.docintel.validation.internal.TaxIdRule;
import com.docintel.validation.internal.VatAmountRule;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;

/**
 * Validador de facturas. Orden fijo: incidencias de formato y obligatorios (primera fase); identificadores fiscales,
 * respaldo de citas, suma de líneas, total, cuota de IVA y vencimiento (segunda fase).
 */
public final class InvoiceValidator {

    private final RulePipeline<InvoiceExtraction> pipeline = new RulePipeline<>(
            List.of(new FormatIssueRule<>(), new RequiredFieldsRule<>(InvoiceValidator::requiredFields)),
            List.of(new TaxIdRule<>(), new QuoteSupportRule<>(), new InvoiceLineSumRule(), new InvoiceTotalRule(),
                    new VatAmountRule(), new DueDateRule()));

    public ValidationReport validate(InvoiceExtraction invoice, Map<Integer, String> pageTexts) {
        return ValidationReport.of(pipeline.run(invoice, pageTexts));
    }

    private static SequencedMap<String, ExtractedField<?>> requiredFields(InvoiceExtraction invoice) {
        SequencedMap<String, ExtractedField<?>> required = new LinkedHashMap<>();
        required.put("number", invoice.number());
        required.put("issueDate", invoice.issueDate());
        required.put("issuer.name", invoice.issuer().name());
        required.put("issuer.taxId", invoice.issuer().taxId());
        required.put("taxableBase", invoice.taxableBase());
        required.put("total", invoice.total());
        return required;
    }
}
