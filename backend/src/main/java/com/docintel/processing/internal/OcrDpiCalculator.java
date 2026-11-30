package com.docintel.processing.internal;

import java.util.OptionalInt;

/**
 * Calcula el DPI efectivo de renderizado de una página a partir de su {@code CropBox} en puntos, para que la imagen
 * no supere {@code maxImagePixels}: {@code píxeles(dpi) = ancho × alto × (dpi / 72)²}.
 */
public final class OcrDpiCalculator {

    private final int configuredDpi;
    private final long maxImagePixels;
    private final int minDpi;

    public OcrDpiCalculator(int configuredDpi, long maxImagePixels, int minDpi) {
        if (configuredDpi < 1 || maxImagePixels < 1 || minDpi < 1) {
            throw new IllegalArgumentException("dpi, píxeles y DPI mínimo deben ser ≥ 1");
        }
        this.configuredDpi = configuredDpi;
        this.maxImagePixels = maxImagePixels;
        this.minDpi = minDpi;
    }

    /**
     * DPI efectivo: el configurado si la imagen cabe; si no, {@code floor(72 × sqrt(max / (ancho × alto)))}. Vacío si
     * ese DPI es menor que el mínimo (la página no debe renderizarse).
     */
    public OptionalInt effectiveDpi(double widthPt, double heightPt) {
        double area = widthPt * heightPt;
        double scale = configuredDpi / 72.0;
        if (area * scale * scale <= maxImagePixels) {
            return OptionalInt.of(configuredDpi);
        }
        int reduced = (int) Math.floor(72.0 * Math.sqrt(maxImagePixels / area));
        return reduced >= minDpi ? OptionalInt.of(reduced) : OptionalInt.empty();
    }
}
