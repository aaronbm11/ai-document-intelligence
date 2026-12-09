package com.docintel.evaluation;

import com.docintel.document.DocumentPipeline;
import com.docintel.document.DocumentService;

/**
 * Clases de ejemplo para probar la regla de arquitectura de evaluation sobre document. Solo las importa
 * {@code ArchitectureTest} en ese test; el análisis de las clases de producción no las ve.
 */
final class ArchitectureSamples {

    private ArchitectureSamples() {}

    /** Usa el servicio de document: la regla debe fallar. */
    static final class UsesDocumentService {
        DocumentService service;
    }

    /** Solo usa el pipeline: la regla debe pasar. */
    static final class UsesOnlyDocumentPipeline {
        DocumentPipeline pipeline;
    }
}
