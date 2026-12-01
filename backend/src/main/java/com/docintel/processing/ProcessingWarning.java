package com.docintel.processing;

import java.util.List;
import java.util.Objects;

/**
 * Aviso del procesamiento. {@code page} es nulo solo para {@link WarningCode#NO_TEXT_IN_DOCUMENT}.
 *
 * @param code código del aviso
 * @param page página afectada (≥ 1), o nulo en {@link WarningCode#NO_TEXT_IN_DOCUMENT}
 * @param message texto de diagnóstico en español; puede llevar el detalle técnico del OCR o de una excepción, así que
 *     no se devuelve tal cual al cliente
 * @param args argumentos del aviso como cadenas canónicas (enteros en decimal, sin separadores), tantos como
 *     {@link WarningCode#argumentCount()}; en los avisos con página, el primero es la página. Nunca llevan el detalle
 *     del OCR ni de una excepción. Se guarda una copia inmutable.
 */
public record ProcessingWarning(WarningCode code, Integer page, String message, List<String> args) {

    public ProcessingWarning {
        if (code == null) {
            throw new IllegalArgumentException("code no puede ser nulo");
        }
        if (page != null && page < 1) {
            throw new IllegalArgumentException("page debe ser nulo o ≥ 1: " + page);
        }
        if ((code == WarningCode.NO_TEXT_IN_DOCUMENT) != (page == null)) {
            throw new IllegalArgumentException("solo NO_TEXT_IN_DOCUMENT es un aviso sin página: " + code);
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message no puede ser nulo ni estar en blanco");
        }
        if (args == null || args.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("args no puede ser nulo ni contener elementos nulos");
        }
        if (args.size() != code.argumentCount()) {
            throw new IllegalArgumentException(
                    code + " lleva " + code.argumentCount() + " argumentos, no " + args.size());
        }
        if (page != null && !args.getFirst().equals(Integer.toString(page))) {
            throw new IllegalArgumentException("el primer argumento debe ser la página " + page);
        }
        args = List.copyOf(args);
    }
}
