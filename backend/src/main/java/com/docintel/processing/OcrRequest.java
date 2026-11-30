package com.docintel.processing;

import java.awt.image.BufferedImage;

/** Petición de OCR: número de página (para los mensajes), imagen renderizada y DPI efectivo del renderizado. */
public record OcrRequest(int pageNumber, BufferedImage image, int dpi) {

    public OcrRequest {
        if (pageNumber < 1) {
            throw new IllegalArgumentException("pageNumber debe ser ≥ 1: " + pageNumber);
        }
        if (image == null) {
            throw new IllegalArgumentException("image no puede ser nula");
        }
        if (dpi < 1) {
            throw new IllegalArgumentException("dpi debe ser ≥ 1: " + dpi);
        }
    }
}
