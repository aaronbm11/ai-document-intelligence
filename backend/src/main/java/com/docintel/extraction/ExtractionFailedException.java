package com.docintel.extraction;

import java.util.Optional;

/**
 * Fallo de un extractor: motivo del catálogo {@link ExtractionFailureReason}, mensaje y, solo si el proveedor devolvió
 * un mensaje interpretable con su uso de tokens, los metadatos de la llamada. Nunca tiene causa: así ninguna clase de
 * un SDK de proveedor sale del adaptador.
 */
public final class ExtractionFailedException extends RuntimeException {

    private final ExtractionFailureReason reason;
    private final transient ExtractionMetadata metadata;

    /**
     * @param reason motivo, no nulo
     * @param message mensaje, no nulo ni en blanco; no debe contener la clave, texto del documento ni valores extraídos
     * @param metadata metadatos de la llamada, o {@code null} si no hay
     * @throws IllegalArgumentException si el motivo es nulo o el mensaje es nulo o está en blanco
     */
    public ExtractionFailedException(ExtractionFailureReason reason, String message, ExtractionMetadata metadata) {
        super(checkMessage(reason, message), null, false, true);
        this.reason = reason;
        this.metadata = metadata;
    }

    private static String checkMessage(ExtractionFailureReason reason, String message) {
        if (reason == null) {
            throw new IllegalArgumentException("reason no puede ser nulo");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message no puede ser nulo ni estar en blanco");
        }
        return message;
    }

    public ExtractionFailureReason reason() {
        return reason;
    }

    public Optional<ExtractionMetadata> metadata() {
        return Optional.ofNullable(metadata);
    }
}
