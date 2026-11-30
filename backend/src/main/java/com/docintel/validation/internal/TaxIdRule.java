package com.docintel.validation.internal;

import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Todo {@code taxId} con valor ({@code issuer}, {@code recipient}, {@code supplier}, {@code customer}) debe tener
 * un carácter de control válido; si no, {@code NIF_INVALIDO}.
 */
public final class TaxIdRule<R extends Record> implements ValidationRule<R> {

    @Override
    public List<Finding> apply(R result, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        List<Finding> findings = new ArrayList<>();
        FieldPaths.leaves(result).forEach((path, field) -> {
            if (path.endsWith(".taxId") && field.isPresent() && !TaxIdChecker.isValid((String) field.value())) {
                findings.add(Finding.of(FindingCode.NIF_INVALIDO, path,
                        "Identificador fiscal no válido: \"" + field.value() + "\""));
            }
        });
        return findings;
    }
}
