package com.docintel.processing;

/** Aviso del procesamiento. {@code page} es nulo solo para {@link WarningCode#NO_TEXT_IN_DOCUMENT}. */
public record ProcessingWarning(WarningCode code, Integer page, String message) {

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
    }
}
