package com.docintel.validation.internal;

import com.docintel.extraction.ExtractedField;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import java.util.Set;

/**
 * Recorre un resultado normalizado y devuelve sus campos hoja con su ruta, en el mismo formato que las rutas del
 * esquema ({@code issuer.taxId}, {@code lines[0].amount}). Quedan fuera los metadatos y las incidencias de formato.
 */
final class FieldPaths {

    private static final Set<String> EXCLUDED = Set.of("metadata", "formatIssues");

    private FieldPaths() {}

    static SequencedMap<String, ExtractedField<?>> leaves(Record result) {
        SequencedMap<String, ExtractedField<?>> leaves = new LinkedHashMap<>();
        collectRecord(result, "", leaves);
        return leaves;
    }

    private static void collectRecord(Record record, String prefix, SequencedMap<String, ExtractedField<?>> out) {
        for (RecordComponent component : record.getClass().getRecordComponents()) {
            if (prefix.isEmpty() && EXCLUDED.contains(component.getName())) {
                continue;
            }
            collect(read(component, record), prefix + component.getName(), out);
        }
    }

    private static void collect(Object value, String path, SequencedMap<String, ExtractedField<?>> out) {
        switch (value) {
            case ExtractedField<?> field -> out.put(path, field);
            case List<?> list -> {
                for (int i = 0; i < list.size(); i++) {
                    collect(list.get(i), path + "[" + i + "]", out);
                }
            }
            case Record nested -> collectRecord(nested, path + ".", out);
            default -> throw new IllegalStateException("tipo no previsto en " + path + ": " + value.getClass());
        }
    }

    private static Object read(RecordComponent component, Record record) {
        try {
            return component.getAccessor().invoke(record);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("no se pudo leer " + component.getName(), e);
        }
    }
}
