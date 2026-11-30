package com.docintel.processing;

/**
 * Resultado de un reconocimiento: estado, texto (no nulo; vacío si el estado no es {@code SUCCESS}) y detalle legible
 * del motivo (para el mensaje del aviso; puede ser nulo).
 */
public record OcrResult(OcrStatus status, String text, String detail) {

    public OcrResult {
        if (status == null) {
            throw new IllegalArgumentException("status no puede ser nulo");
        }
        if (text == null) {
            throw new IllegalArgumentException("text no puede ser nulo");
        }
        if (status != OcrStatus.SUCCESS && !text.isEmpty()) {
            throw new IllegalArgumentException("el texto debe estar vacío si el estado no es SUCCESS: " + status);
        }
    }

    public static OcrResult success(String text) {
        return new OcrResult(OcrStatus.SUCCESS, text, null);
    }

    public static OcrResult unavailable(String detail) {
        return new OcrResult(OcrStatus.UNAVAILABLE, "", detail);
    }

    public static OcrResult failed(String detail) {
        return new OcrResult(OcrStatus.FAILED, "", detail);
    }

    public static OcrResult timeout(String detail) {
        return new OcrResult(OcrStatus.TIMEOUT, "", detail);
    }
}
