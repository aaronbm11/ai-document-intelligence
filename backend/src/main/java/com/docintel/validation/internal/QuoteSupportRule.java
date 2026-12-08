package com.docintel.validation.internal;

import com.docintel.extraction.ExtractedField;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Todo campo con valor debe tener una cita no vacía que aparezca en el texto de su página. Se comparan ambos textos
 * en minúsculas y con cualquier secuencia de espacios en blanco (incluidos U+00A0 y U+202F) reducida a un espacio.
 * Los campos corregidos por una persona no necesitan cita.
 */
public final class QuoteSupportRule<R extends Record> implements ValidationRule<R> {

    private final Set<String> correctedPaths;

    /** @param correctedPaths rutas de los campos corregidos por una persona, que la regla se salta */
    public QuoteSupportRule(Set<String> correctedPaths) {
        this.correctedPaths = Set.copyOf(correctedPaths);
    }

    @Override
    public List<Finding> apply(R result, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        List<Finding> findings = new ArrayList<>();
        FieldPaths.leaves(result).forEach((path, field) -> {
            if (field.isPresent() && !correctedPaths.contains(path) && !isSupported(field, pageTexts)) {
                findings.add(Finding.of(FindingCode.SIN_RESPALDO, path));
            }
        });
        return findings;
    }

    static boolean isSupported(ExtractedField<?> field, Map<Integer, String> pageTexts) {
        if (field.quote() == null || field.page() == null) {
            return false;
        }
        String quote = normalize(field.quote());
        String pageText = pageTexts.get(field.page());
        return !quote.isEmpty() && pageText != null && normalize(pageText).contains(quote);
    }

    static String normalize(String text) {
        return text.replaceAll("[\\s\\u00A0\\u202F]+", " ").strip().toLowerCase(Locale.ROOT);
    }
}
