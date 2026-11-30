package com.docintel.validation.internal;

import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Ejecuta las reglas en dos fases y en orden fijo. La primera fase (incidencias de formato y obligatorios) deja un
 * conjunto de rutas ya señaladas que reciben las reglas de la segunda fase. Al final se eliminan los hallazgos
 * repetidos con el mismo código y la misma ruta, conservando el primero.
 */
public final class RulePipeline<R> {

    private final List<ValidationRule<R>> phaseOne;
    private final List<ValidationRule<R>> phaseTwo;

    public RulePipeline(List<ValidationRule<R>> phaseOne, List<ValidationRule<R>> phaseTwo) {
        this.phaseOne = List.copyOf(phaseOne);
        this.phaseTwo = List.copyOf(phaseTwo);
    }

    public List<Finding> run(R result, Map<Integer, String> pageTexts) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(pageTexts, "pageTexts");
        List<Finding> findings = new ArrayList<>();
        for (ValidationRule<R> rule : phaseOne) {
            findings.addAll(rule.apply(result, pageTexts, flaggedPaths(findings)));
        }
        Set<String> flagged = flaggedPaths(findings);
        for (ValidationRule<R> rule : phaseTwo) {
            findings.addAll(rule.apply(result, pageTexts, flagged));
        }
        return deduplicate(findings);
    }

    /** Rutas con {@code CAMPO_OBLIGATORIO_AUSENTE} o {@code FORMATO_INVALIDO}. */
    public static Set<String> flaggedPaths(List<Finding> findings) {
        Set<String> paths = new HashSet<>();
        for (Finding finding : findings) {
            if (finding.code() == FindingCode.CAMPO_OBLIGATORIO_AUSENTE
                    || finding.code() == FindingCode.FORMATO_INVALIDO) {
                paths.add(finding.path());
            }
        }
        return Set.copyOf(paths);
    }

    static List<Finding> deduplicate(List<Finding> findings) {
        Set<String> seen = new LinkedHashSet<>();
        List<Finding> unique = new ArrayList<>();
        for (Finding finding : findings) {
            if (seen.add(finding.code() + "|" + finding.path())) {
                unique.add(finding);
            }
        }
        return unique;
    }
}
