package com.docintel.document;

import java.util.Arrays;
import java.util.Objects;

/**
 * PDF original de un documento. Guarda una copia del contenido y {@link #content()} devuelve otra copia.
 *
 * @param fileName nombre original, tal como se recibió, o {@code null}
 * @param content bytes exactos del PDF, no nulos
 */
public record DocumentContent(String fileName, byte[] content) {

    public DocumentContent {
        Objects.requireNonNull(content, "content");
        content = content.clone();
    }

    /** Copia del PDF original. */
    @Override
    public byte[] content() {
        return content.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DocumentContent that && Objects.equals(fileName, that.fileName)
                && Arrays.equals(content, that.content);
    }

    @Override
    public int hashCode() {
        return Objects.hash(fileName, Arrays.hashCode(content));
    }

    @Override
    public String toString() {
        return "DocumentContent[content=" + content.length + " bytes]";
    }
}
