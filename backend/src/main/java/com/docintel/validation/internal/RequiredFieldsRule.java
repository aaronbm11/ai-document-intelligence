package com.docintel.validation.internal;

import com.docintel.extraction.ExtractedField;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.Function;

/**
 * Campos obligatorios: cada uno sin valor produce {@code CAMPO_OBLIGATORIO_AUSENTE}, salvo que ya tenga
 * {@code FORMATO_INVALIDO} en su ruta.
 */
public final class RequiredFieldsRule<R> implements ValidationRule<R> {

    private final Function<R, SequencedMap<String, ExtractedField<?>>> requiredFields;

    /** @param requiredFields campos obligatorios por ruta, en el orden en que se informan */
    public RequiredFieldsRule(Function<R, SequencedMap<String, ExtractedField<?>>> requiredFields) {
        this.requiredFields = requiredFields;
    }

    @Override
    public List<Finding> apply(R result, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        List<Finding> findings = new ArrayList<>();
        requiredFields.apply(result).forEach((path, field) -> {
            if (!field.isPresent() && !flaggedPaths.contains(path)) {
                findings.add(Finding.of(FindingCode.CAMPO_OBLIGATORIO_AUSENTE, path, "Falta el campo obligatorio"));
            }
        });
        return findings;
    }
}
