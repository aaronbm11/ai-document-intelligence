package com.docintel.validation.internal;

import com.docintel.validation.Finding;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Regla de validación determinista sobre un resultado de extracción.
 *
 * @param <R> tipo de resultado que valida
 */
@FunctionalInterface
public interface ValidationRule<R> {

    /**
     * @param result resultado normalizado
     * @param pageTexts texto por página del documento
     * @param flaggedPaths rutas que ya tienen {@code CAMPO_OBLIGATORIO_AUSENTE} o {@code FORMATO_INVALIDO} (vacío
     *     en la primera fase)
     */
    List<Finding> apply(R result, Map<Integer, String> pageTexts, Set<String> flaggedPaths);
}
