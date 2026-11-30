package com.docintel.validation;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.ExtractedField;
import com.docintel.validation.internal.DeliveryNoteLinesRule;
import com.docintel.validation.internal.DeliveryNoteValuedTotalRule;
import com.docintel.validation.internal.FormatIssueRule;
import com.docintel.validation.internal.QuoteSupportRule;
import com.docintel.validation.internal.RequiredFieldsRule;
import com.docintel.validation.internal.RulePipeline;
import com.docintel.validation.internal.TaxIdRule;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;

/**
 * Validador de albaranes. Orden fijo: incidencias de formato y obligatorios, incluidas las cantidades de cada línea
 * (primera fase); líneas y cantidades positivas, identificadores fiscales, respaldo de citas y coherencia del albarán
 * valorado (segunda fase).
 */
public final class DeliveryNoteValidator {

    private final RulePipeline<DeliveryNoteExtraction> pipeline = new RulePipeline<>(
            List.of(new FormatIssueRule<>(), new RequiredFieldsRule<>(DeliveryNoteValidator::requiredFields)),
            List.of(new DeliveryNoteLinesRule(), new TaxIdRule<>(), new QuoteSupportRule<>(),
                    new DeliveryNoteValuedTotalRule()));

    public ValidationReport validate(DeliveryNoteExtraction note, Map<Integer, String> pageTexts) {
        return ValidationReport.of(pipeline.run(note, pageTexts));
    }

    private static SequencedMap<String, ExtractedField<?>> requiredFields(DeliveryNoteExtraction note) {
        SequencedMap<String, ExtractedField<?>> required = new LinkedHashMap<>();
        required.put("number", note.number());
        required.put("date", note.date());
        required.put("supplier.name", note.supplier().name());
        for (int i = 0; i < note.lines().size(); i++) {
            required.put("lines[" + i + "].quantity", note.lines().get(i).quantity());
        }
        return required;
    }
}
