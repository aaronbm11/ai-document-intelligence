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
import java.util.Set;

/**
 * Validador de facturas. Orden fijo: incidencias de formato y obligatorios (primera fase); identificadores fiscales,
 * respaldo de citas, suma de líneas, total, cuota de IVA y vencimiento (segunda fase).
 */
public final class InvoiceValidator {

    public ValidationReport validate(InvoiceExtraction invoice, Map<Integer, String> pageTexts) {
        return validate(invoice, pageTexts, Set.of());
    }

    /**
     * Valida una factura con campos corregidos por una persona.
     *
     * @param correctedPaths rutas de los campos corregidos, que no necesitan cita; el resto de reglas se les aplica
     * igual
     */
    public ValidationReport validate(InvoiceExtraction invoice, Map<Integer, String> pageTexts,
            Set<String> correctedPaths) {
        return ValidationReport.of(pipeline(correctedPaths).run(invoice, pageTexts));
    }

    private static RulePipeline<InvoiceExtraction> pipeline(Set<String> correctedPaths) {
        return new RulePipeline<>(
                List.of(new FormatIssueRule<>(), new RequiredFieldsRule<>(InvoiceValidator::requiredFields)),
                List.of(new TaxIdRule<>(), new QuoteSupportRule<>(correctedPaths), new InvoiceLineSumRule(),
                        new InvoiceTotalRule(), new VatAmountRule(), new DueDateRule()));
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
