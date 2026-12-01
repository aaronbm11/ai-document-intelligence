package com.docintel.extraction;

/**
 * Catálogo cerrado de motivos por los que un extractor no puede producir el resultado. {@link #retryable()} indica si
 * repetir la misma petición más tarde puede funcionar sin cambiar nada.
 */
public enum ExtractionFailureReason {
    /** El extractor no está configurado (por ejemplo, falta la clave del proveedor). */
    NOT_CONFIGURED(false),
    /** El proveedor rechazó las credenciales (HTTP 401/403). */
    AUTHENTICATION_FAILED(false),
    /** El proveedor rechazó la petición (otros 4xx). */
    REQUEST_REJECTED(false),
    /** Límite de peticiones del proveedor (HTTP 429). */
    RATE_LIMITED(true),
    /** El proveedor no está disponible (5xx o error de conexión). */
    PROVIDER_UNAVAILABLE(true),
    /** Tiempo de espera agotado. */
    TIMEOUT(true),
    /** La salida se cortó al alcanzar el máximo de tokens. */
    TRUNCATED(false),
    /** El modelo rechazó la petición. */
    REFUSED(false),
    /** La respuesta no trae texto. */
    EMPTY_RESPONSE(false),
    /** La respuesta no es interpretable o no cumple el esquema. */
    INVALID_RESPONSE(false);

    private final boolean retryable;

    ExtractionFailureReason(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
