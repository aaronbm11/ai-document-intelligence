package com.docintel.document.api;

import com.docintel.review.ReviewStatus;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Parámetros de la lista de documentos, ya validados.
 *
 * @param reviewStatus estado de revisión por el que filtrar, o vacío para todos
 * @param page número de página, de 0 a {@value #MAX_PAGE}
 * @param size tamaño de página, de 1 a {@value #MAX_SIZE}
 */
record DocumentListQuery(Optional<ReviewStatus> reviewStatus, int page, int size) {

    static final int MAX_PAGE = 100_000;
    static final int MAX_SIZE = 100;
    static final int DEFAULT_SIZE = 20;

    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,6}");

    /**
     * Lee los parámetros tal como llegan; {@code null} es que no se han enviado. Enviados en blanco no son válidos.
     *
     * @throws InvalidParameterException si alguno no es válido
     */
    static DocumentListQuery parse(String reviewStatus, String page, String size) {
        return new DocumentListQuery(Optional.ofNullable(reviewStatus).map(DocumentListQuery::status),
                number(page, 0, 0, MAX_PAGE), number(size, DEFAULT_SIZE, 1, MAX_SIZE));
    }

    private static ReviewStatus status(String text) {
        try {
            return ReviewStatus.valueOf(text);
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterException();
        }
    }

    private static int number(String text, int defaultValue, int min, int max) {
        if (text == null) {
            return defaultValue;
        }
        if (!NUMBER.matcher(text).matches()) {
            throw new InvalidParameterException();
        }
        int value = Integer.parseInt(text);
        if (value < min || value > max) {
            throw new InvalidParameterException();
        }
        return value;
    }
}
