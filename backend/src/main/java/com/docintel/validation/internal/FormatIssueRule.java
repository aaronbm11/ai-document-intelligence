package com.docintel.validation.internal;

import com.docintel.extraction.ExtractionResult;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Convierte cada incidencia de formato del resultado en un hallazgo {@code FORMATO_INVALIDO} con el texto original. */
public final class FormatIssueRule<R extends ExtractionResult> implements ValidationRule<R> {

    @Override
    public List<Finding> apply(R result, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        return result.formatIssues().stream()
                .map(issue -> Finding.of(FindingCode.FORMATO_INVALIDO, issue.path(),
                        "Valor con formato no válido: \"" + issue.rawValue() + "\""))
                .toList();
    }
}
