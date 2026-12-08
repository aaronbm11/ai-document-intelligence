package com.docintel.document.persistence;

import com.docintel.review.AppliedChange;
import com.docintel.review.ChangeOperation;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Convierte los cambios de una corrección al JSON de la columna {@code review_action.changes} y al revés: una lista de
 * objetos con las claves {@code op}, {@code path}, {@code previousValue}, {@code newValue} y {@code removedEntry},
 * siempre presentes. Usa un {@link JsonMapper} propio y estricto, como {@link ResultJsonCodec}: una clave desconocida o
 * ausente hace fallar la lectura con {@link IllegalStateException}.
 */
final class ChangesJsonCodec {

    /** Cambio guardado. */
    private record StoredChange(String op, String path, String previousValue, String newValue,
            Map<String, String> removedEntry) {}

    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    String write(List<AppliedChange> changes) {
        return mapper.writeValueAsString(changes.stream().map(change -> new StoredChange(change.op().name(),
                change.path(), change.previousValue(), change.newValue(), change.removedEntry())).toList());
    }

    /** @throws IllegalStateException si el JSON no cumple el formato o los cambios no cumplen sus invariantes */
    List<AppliedChange> read(String json) {
        try {
            return mapper.readValue(json, new TypeReference<List<StoredChange>>() {}).stream()
                    .map(change -> new AppliedChange(ChangeOperation.valueOf(change.op()), change.path(),
                            change.previousValue(), change.newValue(), change.removedEntry()))
                    .toList();
        } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
            throw new IllegalStateException("los cambios guardados no cumplen su formato: "
                    + e.getClass().getSimpleName(), e);
        }
    }
}
