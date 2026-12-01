/**
 * Módulo extraction: tipos de documento, clasificación y enrutado, contrato del resultado de extracción normalizado, contrato del clasificador de documentos ({@code DocumentClassifier}, que produce la {@code ClassificationResult}), contrato del extractor de documentos (LLM), su fallo tipado común ({@code ExtractionFailedException}) y normalización de la salida bruta. API pública en la raíz del paquete; implementación en {@code extraction.internal}; los adaptadores de proveedores de LLM viven en {@code extraction.adapter}: los de Claude (Anthropic), {@code ClaudeDocumentExtractor} y {@code ClaudeDocumentClassifier}, en {@code extraction.adapter.claude}, que es el único paquete que puede depender del SDK {@code com.anthropic} y de Jackson 2.
 */
package com.docintel.extraction;
