package com.docintel.extraction;

import java.util.Arrays;
import java.util.Objects;

/** Catálogo cerrado de tipos de documento. */
public enum DocumentType {
    INVOICE,
    DELIVERY_NOTE,
    UNSUPPORTED;

    /**
     * Convierte un texto en un tipo de documento.
     *
     * @throws IllegalArgumentException si el texto no es exactamente uno de los tipos del catálogo
     */
    public static DocumentType fromText(String text) {
        Objects.requireNonNull(text, "el tipo de documento no puede ser nulo");
        return Arrays.stream(values())
                .filter(type -> type.name().equals(text))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "'" + text + "' no es un tipo de documento válido; valores admitidos: "
                                + Arrays.toString(values())));
    }
}
