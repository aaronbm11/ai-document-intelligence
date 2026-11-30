package com.docintel.processing;

/** Origen del texto de una página procesada. */
public enum TextSource {
    /** Texto nativo extraído con PDFBox. */
    NATIVE,
    /** Texto reconocido por OCR. */
    OCR,
    /** Sin texto: la página no tenía texto útil y el OCR no dio resultado. */
    EMPTY
}
