package com.docintel.extraction;

import java.util.Objects;

/**
 * Incidencia de formato: un valor bruto que no se pudo normalizar. El campo afectado queda ausente y aquí se
 * conservan su ruta (por ejemplo {@code lines[1].amount}), el texto original, la página y la cita brutas.
 */
public record FormatIssue(String path, String rawValue, Integer page, String quote) {

    public FormatIssue {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(rawValue, "rawValue");
    }
}
