package com.docintel.extraction;

/**
 * Campo hoja del resultado de extracción con su evidencia: {@code { value, page, quote }}.
 *
 * <p>Invariantes: si {@code value} es nulo, {@code page} y {@code quote} también lo son (campo ausente); si
 * {@code page} no es nulo, es mayor o igual que 1. Un valor sin página o sin cita se puede construir: la
 * validación lo marcará como sin respaldo.
 */
public record ExtractedField<T>(T value, Integer page, String quote) {

    private static final ExtractedField<?> ABSENT = new ExtractedField<>(null, null, null);

    public ExtractedField {
        if (value == null && (page != null || quote != null)) {
            throw new IllegalArgumentException("un campo sin valor no puede tener página ni cita");
        }
        if (page != null && page < 1) {
            throw new IllegalArgumentException("la página debe ser mayor o igual que 1: " + page);
        }
    }

    /** Campo ausente: {@code { value: null, page: null, quote: null }}. */
    @SuppressWarnings("unchecked")
    public static <T> ExtractedField<T> absent() {
        return (ExtractedField<T>) ABSENT;
    }

    public boolean isPresent() {
        return value != null;
    }
}
