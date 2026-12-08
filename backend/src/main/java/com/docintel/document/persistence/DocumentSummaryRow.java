package com.docintel.document.persistence;

import java.time.Instant;
import java.util.UUID;

/**
 * Columnas de {@code document} que lee la lista. Los nombres son los de las propiedades de {@link DocumentEntity}:
 * Spring Data selecciona solo esas columnas, sin {@code result}.
 */
record DocumentSummaryRow(UUID id, String fileName, Instant createdAt, int pageCount, String status, String outcome,
        String documentType, String reviewStatus) {}
