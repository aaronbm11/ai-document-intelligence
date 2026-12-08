package com.docintel.extraction;

import java.util.Map;
import java.util.Optional;

/**
 * Contrato del extractor de documentos. La lógica de negocio solo conoce esta interfaz; los adaptadores de
 * proveedores de LLM (en {@code extraction.adapter}, por ejemplo {@code extraction.adapter.claude}) la implementan sin
 * cambiarla.
 *
 * <p>Si una implementación no puede producir el resultado, lanza {@link ExtractionFailedException} con un motivo de
 * {@link ExtractionFailureReason}; nunca excepciones propias de un proveedor.
 */
public interface DocumentExtractor {

    /**
     * Extrae el resultado normalizado del tipo indicado a partir del texto por página.
     *
     * @param type tipo resuelto: {@code INVOICE} o {@code DELIVERY_NOTE}
     * @param pageTexts mapa no vacío de número de página (≥ 1) a texto
     * @return {@link InvoiceExtraction} o {@link DeliveryNoteExtraction} con sus incidencias de formato y metadatos
     * @throws IllegalArgumentException si la petición no cumple {@link #checkRequest(DocumentType, Map)}
     * @throws ExtractionFailedException si el extractor no puede producir el resultado (no configurado, error del
     *     proveedor, respuesta no utilizable...)
     */
    ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts);

    /**
     * Proveedor y modelo configurados, sin llamar al proveedor, o vacío si la implementación no los conoce.
     */
    default Optional<LlmModel> model() {
        return Optional.empty();
    }

    /**
     * Precondiciones comunes a cualquier implementación: tipo distinto de {@code UNSUPPORTED} y texto por página no
     * vacío con números de página ≥ 1. Las implementaciones la invocan antes de producir ningún resultado.
     */
    static void checkRequest(DocumentType type, Map<Integer, String> pageTexts) {
        if (type == null || type == DocumentType.UNSUPPORTED) {
            throw new IllegalArgumentException("solo se extraen INVOICE o DELIVERY_NOTE: " + type);
        }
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
