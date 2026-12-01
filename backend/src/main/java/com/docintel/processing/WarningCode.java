package com.docintel.processing;

/**
 * Avisos del procesamiento que no impiden obtener un documento procesado. Cada código declara cuántos argumentos lleva
 * su aviso ({@link ProcessingWarning#args()}).
 */
public enum WarningCode {
    /** El motor de OCR no está disponible (por ejemplo, falta el binario). Argumentos: página. */
    OCR_UNAVAILABLE(1),
    /** El OCR o el renderizado de la página falló. Argumentos: página. */
    OCR_FAILED(1),
    /** El OCR agotó el tiempo máximo. Argumentos: página. */
    OCR_TIMEOUT(1),
    /** El OCR terminó bien pero no reconoció texto. Argumentos: página. */
    OCR_NO_TEXT(1),
    /**
     * La página es demasiado grande para renderizarla incluso al DPI mínimo. Argumentos: página, píxeles máximos de la
     * imagen y DPI mínimo.
     */
    OCR_PAGE_TOO_LARGE(3),
    /** Ninguna página del documento tiene texto (aviso sin página). Sin argumentos. */
    NO_TEXT_IN_DOCUMENT(0);

    private final int argumentCount;

    WarningCode(int argumentCount) {
        this.argumentCount = argumentCount;
    }

    /** Número de argumentos del aviso. */
    public int argumentCount() {
        return argumentCount;
    }
}
