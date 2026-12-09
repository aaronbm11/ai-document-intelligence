package com.docintel.evaluation;

import com.docintel.validation.FindingCode;
import java.util.Objects;

/**
 * Hallazgo de validación esperado o observado: código y ruta del campo ({@code issuer.taxId}, {@code lines[1].quantity}).
 */
public record ExpectedFinding(FindingCode code, String path) {

    public ExpectedFinding {
        Objects.requireNonNull(code, "code");
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("path no puede ser nulo ni estar en blanco");
        }
    }
}
