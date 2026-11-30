package com.docintel.processing;

/** Avisos del procesamiento que no impiden obtener un documento procesado. */
public enum WarningCode {
    /** El motor de OCR no está disponible (por ejemplo, falta el binario). */
    OCR_UNAVAILABLE,
    /** El OCR o el renderizado de la página falló. */
    OCR_FAILED,
    /** El OCR agotó el tiempo máximo. */
    OCR_TIMEOUT,
    /** El OCR terminó bien pero no reconoció texto. */
    OCR_NO_TEXT,
    /** La página es demasiado grande para renderizarla incluso al DPI mínimo. */
    OCR_PAGE_TOO_LARGE,
    /** Ninguna página del documento tiene texto (aviso sin página). */
    NO_TEXT_IN_DOCUMENT
}
