package com.docintel.processing;

import java.time.Duration;
import java.util.List;

/**
 * Metadatos del procesamiento: nombre de fichero recibido (informativo, puede ser nulo), tamaño en bytes, número de
 * páginas, páginas enviadas a OCR (en orden, con resultado o sin él) y duración total.
 */
public record ProcessingMetadata(
        String fileName, long sizeBytes, int pageCount, List<Integer> ocrPages, Duration duration) {

    public ProcessingMetadata {
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes no puede ser negativo: " + sizeBytes);
        }
        if (pageCount < 1) {
            throw new IllegalArgumentException("pageCount debe ser ≥ 1: " + pageCount);
        }
        if (ocrPages == null) {
            throw new IllegalArgumentException("ocrPages no puede ser nulo");
        }
        ocrPages = List.copyOf(ocrPages);
        int previous = 0;
        for (int page : ocrPages) {
            if (page <= previous || page > pageCount) {
                throw new IllegalArgumentException(
                        "ocrPages debe estar ordenada, sin repetidos y entre 1 y " + pageCount + ": " + ocrPages);
            }
            previous = page;
        }
        if (duration == null || duration.isNegative()) {
            throw new IllegalArgumentException("duration no puede ser nula ni negativa: " + duration);
        }
    }
}
