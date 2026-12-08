package com.docintel.review;

import java.util.Objects;

/**
 * Error en un dato de una acción de revisión. No lleva el valor enviado.
 *
 * @param field dato con el error: {@code reviewer}, {@code reason}, {@code changes}, {@code changes[1].path} o
 *     {@code changes[1].value}
 * @param code motivo
 */
public record ReviewError(String field, ReviewErrorCode code) {

    public ReviewError {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(code, "code");
    }
}
