package com.docintel.document;

import java.time.Instant;
import java.util.UUID;

/**
 * Documento guardado: su id, el SHA-256 de su contenido, la fecha en que se guardó y el resultado completo del
 * pipeline, tal como se guardó.
 *
 * @param id identificador, no nulo
 * @param sha256 SHA-256 del PDF en hexadecimal en minúscula, no nulo
 * @param createdAt fecha en que se guardó, no nula
 * @param result resultado completado del pipeline, no nulo
 */
public record StoredDocument(UUID id, String sha256, Instant createdAt, PipelineResult.Completed result) {

    public StoredDocument {
        if (id == null || sha256 == null || createdAt == null || result == null) {
            throw new IllegalArgumentException("id, sha256, createdAt y result no pueden ser nulos");
        }
    }
}
