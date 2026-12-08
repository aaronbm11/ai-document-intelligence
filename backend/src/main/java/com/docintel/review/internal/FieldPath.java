package com.docintel.review.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ruta de un campo, una lista o una entrada, separada en nombres ({@link String}) e índices ({@link Integer}):
 * {@code lines[1].amount} es {@code ["lines", 1, "amount"]}. Las rutas se comparan elemento a elemento, nunca por
 * prefijo de texto: {@code lines[1]} no contiene a {@code lines[10]}.
 */
record FieldPath(List<Object> elements) {

    /** Nombre con un índice opcional, sin ceros a la izquierda y que cabe en un {@code int}. */
    private static final Pattern SEGMENT = Pattern.compile("([A-Za-z]+)(?:\\[(0|[1-9][0-9]{0,8})])?");

    FieldPath {
        elements = List.copyOf(elements);
    }

    /** Ruta de un texto, o vacío si no tiene forma de ruta. */
    static Optional<FieldPath> parse(String text) {
        List<Object> elements = new ArrayList<>();
        for (String segment : text.split("\\.", -1)) {
            Matcher matcher = SEGMENT.matcher(segment);
            if (!matcher.matches()) {
                return Optional.empty();
            }
            elements.add(matcher.group(1));
            if (matcher.group(2) != null) {
                elements.add(Integer.valueOf(matcher.group(2)));
            }
        }
        return Optional.of(new FieldPath(elements));
    }

    FieldPath child(Object element) {
        List<Object> child = new ArrayList<>(elements);
        child.add(element);
        return new FieldPath(child);
    }

    /** ¿Es esta ruta la otra o una que la contiene? */
    boolean contains(FieldPath other) {
        return other.elements.size() >= elements.size()
                && other.elements.subList(0, elements.size()).equals(elements);
    }

    /**
     * Esta ruta después de borrar una entrada: vacío si estaba dentro de ella; con el índice uno menos si estaba en una
     * entrada posterior de la misma lista; y si no, igual.
     */
    Optional<FieldPath> afterRemoving(FieldPath entry) {
        int last = entry.elements.size() - 1;
        FieldPath list = new FieldPath(entry.elements.subList(0, last));
        if (!list.contains(this) || elements.size() <= last) {
            return Optional.of(this);
        }
        int removed = (Integer) entry.elements.get(last);
        int index = (Integer) elements.get(last);
        if (index == removed) {
            return Optional.empty();
        }
        if (index < removed) {
            return Optional.of(this);
        }
        List<Object> shifted = new ArrayList<>(elements);
        shifted.set(last, index - 1);
        return Optional.of(new FieldPath(shifted));
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        for (Object element : elements) {
            if (element instanceof Integer index) {
                text.append('[').append(index).append(']');
            } else {
                text.append(text.isEmpty() ? "" : ".").append(element);
            }
        }
        return text.toString();
    }
}
