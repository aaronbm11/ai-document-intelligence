package com.docintel.processing;

/**
 * Página procesada. {@code ocrDpi} es el DPI efectivo con el que la página se renderizó y se envió al OCR (lo haya
 * reconocido o no); es {@code null} si la página no llegó a enviarse al OCR.
 */
public record ProcessedPage(int number, String text, TextSource source, Integer ocrDpi) {

    public ProcessedPage {
        if (number < 1) {
            throw new IllegalArgumentException("el número de página debe ser ≥ 1: " + number);
        }
        if (text == null) {
            throw new IllegalArgumentException("text no puede ser nulo");
        }
        if (source == null) {
            throw new IllegalArgumentException("source no puede ser nulo");
        }
        if (ocrDpi != null && ocrDpi < 1) {
            throw new IllegalArgumentException("ocrDpi debe ser nulo o ≥ 1: " + ocrDpi);
        }
        if (source == TextSource.NATIVE && ocrDpi != null) {
            throw new IllegalArgumentException("una página NATIVE no pasa por OCR y no tiene ocrDpi");
        }
        if (source == TextSource.OCR && ocrDpi == null) {
            throw new IllegalArgumentException("una página OCR debe tener ocrDpi");
        }
        if (source == TextSource.EMPTY && !text.isEmpty()) {
            throw new IllegalArgumentException("una página EMPTY tiene texto vacío");
        }
    }
}
