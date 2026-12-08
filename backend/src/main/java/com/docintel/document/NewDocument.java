package com.docintel.document;

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Documento que se va a guardar: id, SHA-256, fecha, el PDF original y el resultado completado del pipeline.
 * Invariantes (si no se cumplen, {@link IllegalArgumentException}):
 *
 * <ul>
 *   <li>id, fecha y resultado no nulos;
 *   <li>{@code sha256} con exactamente 64 caracteres hexadecimales en minúscula;
 *   <li>{@code content} no nulo ni vacío, con la longitud de {@code sizeBytes} del resultado.
 * </ul>
 *
 * <p>Guarda una copia del contenido y {@link #content()} devuelve otra copia.
 */
public record NewDocument(UUID id, String sha256, Instant createdAt, byte[] content,
        PipelineResult.Completed result) {

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public NewDocument {
        if (id == null || createdAt == null || result == null) {
            throw new IllegalArgumentException("id, createdAt y result no pueden ser nulos");
        }
        if (sha256 == null || !SHA256.matcher(sha256).matches()) {
            throw new IllegalArgumentException("sha256 debe tener 64 caracteres hexadecimales en minúscula");
        }
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("content no puede ser nulo ni estar vacío");
        }
        long sizeBytes = result.processing().metadata().sizeBytes();
        if (content.length != sizeBytes) {
            throw new IllegalArgumentException("la longitud de content (" + content.length
                    + ") no coincide con sizeBytes del resultado (" + sizeBytes + ")");
        }
        content = content.clone();
    }

    /** Copia del PDF original. */
    @Override
    public byte[] content() {
        return content.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof NewDocument that && id.equals(that.id) && sha256.equals(that.sha256)
                && createdAt.equals(that.createdAt) && Arrays.equals(content, that.content)
                && result.equals(that.result);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, sha256, createdAt, Arrays.hashCode(content), result);
    }

    @Override
    public String toString() {
        return "NewDocument[id=" + id + ", sha256=" + sha256 + ", createdAt=" + createdAt + ", content="
                + content.length + " bytes]";
    }
}
