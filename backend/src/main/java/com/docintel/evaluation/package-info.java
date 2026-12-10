/**
 * Módulo evaluation: evaluación de los modelos de extracción con el dataset etiquetado ({@code evaluation/dataset/v1}).
 *
 * <ul>
 *   <li>Dataset: {@link com.docintel.evaluation.DatasetReader} lee el manifiesto, comprueba el SHA-256 de cada PDF y
 *       carga las etiquetas ({@link com.docintel.evaluation.DatasetLabel}).
 *   <li>Ejecución: {@link com.docintel.evaluation.EvaluationRunner} enseña el plan o, con {@code --confirm-spend}, lleva
 *       cada par (documento, modelo) por el {@code DocumentPipeline} real con el extractor de ese modelo, con un tope de
 *       gasto acumulado ({@link com.docintel.evaluation.CostEstimate}), y registra cada intento
 *       ({@link com.docintel.evaluation.AttemptLog}).
 *   <li>Resultados: {@link com.docintel.evaluation.FieldComparison}, {@link com.docintel.evaluation.EvaluationMetrics}
 *       y {@link com.docintel.evaluation.ReportWriter} ({@code report.json} y {@code report.md}).
 * </ul>
 *
 * <p>Sin Spring (solo {@code evaluation.app} lo conoce), sin el SDK del LLM y, de {@code document}, solo con los tipos
 * del pipeline. Ningún otro módulo depende de este.
 */
package com.docintel.evaluation;
