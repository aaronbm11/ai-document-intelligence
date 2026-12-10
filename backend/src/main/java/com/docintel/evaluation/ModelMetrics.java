package com.docintel.evaluation;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Métricas de un modelo (decisión 10 del diseño). La clasificación, los tokens de clasificación y el coste por
 * documento se calculan sobre el conjunto común; el resto, sobre el conjunto común de extracción.
 *
 * @param classification documentos bien clasificados
 * @param fields campos de cabecera {@code CORRECTO} sobre todos
 * @param fieldsWithValue campos {@code CORRECTO} sobre los que tienen valor esperado
 * @param invented número de {@code INVENTADO}
 * @param failuresByPath por ruta, cuántas veces falla y con qué resultado
 * @param lines líneas correctas sobre la suma del máximo entre esperadas y extraídas
 * @param exactLineCount documentos con el número exacto de líneas sobre los documentos con líneas esperadas
 * @param taxBreakdown entradas de desglose correctas, como las líneas
 * @param unsupportedQuotes hallazgos {@code SIN_RESPALDO} sobre campos hoja con valor de las extracciones
 *     {@code EXTRACTED}
 * @param decisionAgreement documentos cuyo estado observado es la decisión esperada
 * @param seededErrors hallazgos esperados observados (código y ruta)
 * @param latencyMeanMillis latencia media de las llamadas de extracción, o {@code null} sin llamadas
 * @param latencyP90Millis p90 por rango más cercano, o {@code null} sin llamadas
 * @param extractionTokens tokens de las llamadas de extracción del conjunto común de extracción
 * @param classificationTokens tokens de las llamadas de clasificación del conjunto común
 * @param totalCostUsd coste de todos los intentos del modelo, definitivos o no, con el coste imputado
 * @param costPerDocumentUsd coste de los intentos definitivos del conjunto común ÷ sus documentos, o {@code null}
 */
public record ModelMetrics(
        String model,
        Ratio classification,
        Ratio fields,
        Ratio fieldsWithValue,
        int invented,
        Map<String, Map<FieldResult, Integer>> failuresByPath,
        Ratio lines,
        Ratio exactLineCount,
        Ratio taxBreakdown,
        Ratio unsupportedQuotes,
        Ratio decisionAgreement,
        Ratio seededErrors,
        Long latencyMeanMillis,
        Long latencyP90Millis,
        Tokens extractionTokens,
        Tokens classificationTokens,
        BigDecimal totalCostUsd,
        BigDecimal costPerDocumentUsd) {

    public ModelMetrics {
        failuresByPath = Map.copyOf(failuresByPath);
    }

    /** Tokens: sumas y medias por documento (un decimal), o medias {@code null} sin documentos. */
    public record Tokens(long input, long output, BigDecimal meanInputPerDocument,
            BigDecimal meanOutputPerDocument) {}
}
