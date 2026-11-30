package com.docintel.validation;

import java.util.Objects;

/** Hallazgo de validación: código, severidad (siempre la propia del código), ruta del campo afectado (por ejemplo {@code lines[0].amount}) y mensaje. */
public record Finding(FindingCode code, Severity severity, String path, String message) {

    public Finding {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(message, "message");
        if (severity != code.severity()) {
            throw new IllegalArgumentException(
                    "la severidad de " + code + " es " + code.severity() + ", no " + severity);
        }
    }

    /** Hallazgo con la severidad propia de su código. */
    public static Finding of(FindingCode code, String path, String message) {
        return new Finding(code, code.severity(), path, message);
    }
}
