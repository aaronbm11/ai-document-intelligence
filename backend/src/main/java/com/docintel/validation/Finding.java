package com.docintel.validation;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Hallazgo de validación: código, severidad (siempre la propia del código), ruta del campo afectado (por ejemplo
 * {@code lines[0].amount}) y argumentos. No lleva texto en ningún idioma: el mensaje lo genera quien presenta el
 * hallazgo a partir del código y los argumentos.
 *
 * @param args datos del mensaje del hallazgo, tantos como {@link FindingCode#argumentCount()}, como cadenas canónicas:
 *     decimales con {@code toPlainString()} y la escala que tengan, fechas ISO 8601 y texto del documento tal cual. Se
 *     guarda una copia inmutable.
 */
public record Finding(FindingCode code, Severity severity, String path, List<String> args) {

    public Finding {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(path, "path");
        if (severity != code.severity()) {
            throw new IllegalArgumentException(
                    "la severidad de " + code + " es " + code.severity() + ", no " + severity);
        }
        if (args == null || args.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("args no puede ser nulo ni contener elementos nulos");
        }
        if (args.size() != code.argumentCount()) {
            throw new IllegalArgumentException(
                    code + " lleva " + code.argumentCount() + " argumentos, no " + args.size());
        }
        args = List.copyOf(args);
    }

    /** Hallazgo con la severidad propia de su código. */
    public static Finding of(FindingCode code, String path, String... args) {
        if (args == null) {
            throw new IllegalArgumentException("args no puede ser nulo");
        }
        return new Finding(code, code.severity(), path, Arrays.asList(args));
    }
}
