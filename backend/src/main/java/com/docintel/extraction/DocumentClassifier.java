package com.docintel.extraction;

import java.util.Map;
import java.util.Optional;

/**
 * Contrato del clasificador de documentos. La lógica de negocio solo conoce esta interfaz; los adaptadores de
 * proveedores de LLM (en {@code extraction.adapter}) la implementan sin cambiarla.
 *
 * <p>Si una implementación no puede clasificar, lanza {@link ExtractionFailedException} con un motivo de
 * {@link ExtractionFailureReason}, el mismo catálogo que el extractor; nunca excepciones propias de un proveedor. El
 * nombre de la excepción es anterior al clasificador: aquí significa «falló la llamada al LLM», no solo la extracción.
 */
public interface DocumentClassifier {

    /**
     * Clasifica el documento a partir de su texto por página (normalmente, un extracto de las primeras páginas).
     *
     * @param pageTexts mapa no vacío de número de página (≥ 1) a texto no nulo
     * @return la clasificación y, si la implementación los tiene, los metadatos de la llamada
     * @throws IllegalArgumentException si la petición no cumple {@link #checkRequest(Map)}
     * @throws ExtractionFailedException si no se puede clasificar (no configurado, error del proveedor, respuesta no
     *     utilizable...)
     */
    ClassifierOutput classify(Map<Integer, String> pageTexts);

    /**
     * Proveedor y modelo configurados, sin llamar al proveedor, o vacío si la implementación no los conoce.
     */
    default Optional<LlmModel> model() {
        return Optional.empty();
    }

    /**
     * Precondiciones comunes a cualquier implementación: texto por página no nulo ni vacío, con números de página ≥ 1
     * y textos no nulos. Las implementaciones la invocan antes de producir ningún resultado.
     *
     * @throws IllegalArgumentException si no se cumplen
     */
    static void checkRequest(Map<Integer, String> pageTexts) {
        if (pageTexts == null || pageTexts.isEmpty()) {
            throw new IllegalArgumentException("el texto por página no puede estar vacío");
        }
        for (Map.Entry<Integer, String> page : pageTexts.entrySet()) {
            if (page.getKey() == null || page.getKey() < 1) {
                throw new IllegalArgumentException("número de página no válido: " + page.getKey());
            }
            if (page.getValue() == null) {
                throw new IllegalArgumentException("el texto de la página " + page.getKey() + " no puede ser nulo");
            }
        }
    }
}
