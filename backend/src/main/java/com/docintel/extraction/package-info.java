/**
 * Módulo extraction: tipos de documento, clasificación y enrutado, contrato del resultado de extracción normalizado, contrato del extractor de documentos (LLM) con su fallo tipado ({@code ExtractionFailedException}) y normalización de la salida bruta. API pública en la raíz del paquete; implementación en {@code extraction.internal}; los adaptadores de proveedores de LLM viven en {@code extraction.adapter}: el de Claude (Anthropic), en {@code extraction.adapter.claude}, es el único paquete que puede depender del SDK {@code com.anthropic} y de Jackson 2.
 */
package com.docintel.extraction;
