package com.docintel.extraction;

import java.math.BigDecimal;

/**
 * Precio de un modelo en USD por millón de tokens; los dos son obligatorios y no negativos.
 *
 * @param inputPerMtok precio por millón de tokens de entrada
 * @param outputPerMtok precio por millón de tokens de salida
 */
public record TokenPrice(BigDecimal inputPerMtok, BigDecimal outputPerMtok) {

    public TokenPrice {
        requirePrice(inputPerMtok, "inputPerMtok");
        requirePrice(outputPerMtok, "outputPerMtok");
    }

    private static void requirePrice(BigDecimal price, String name) {
        if (price == null) {
            throw new IllegalArgumentException(name + " es obligatorio");
        }
        if (price.signum() < 0) {
            throw new IllegalArgumentException(name + " no puede ser negativo: " + price);
        }
    }
}
