package com.docintel.review.internal;

import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.FormatIssue;
import com.docintel.review.AppliedChange;
import com.docintel.review.Change;
import com.docintel.review.ChangeOperation;
import com.docintel.review.ReviewError;
import com.docintel.review.ReviewErrorCode;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Aplica cambios a una extracción sin modificarla: cada cambio, en orden, sobre el resultado del anterior. Recorre los
 * records de {@code extraction} por reflexión, así que admite todos sus campos sin nombrarlos.
 *
 * <ul>
 *   <li>{@code SET} deja el campo con su valor y sin página ni cita, lo apunta como corregido y quita la incidencia de
 *       formato de su ruta y las de las rutas que la contienen.
 *   <li>{@code ADD} añade una entrada con todos sus campos ausentes y quita la incidencia de formato de la lista.
 *   <li>{@code REMOVE} borra una entrada con sus incidencias y sus rutas corregidas; las siguientes bajan un puesto con
 *       las suyas.
 * </ul>
 *
 * <p>Un cambio no válido no se aplica, pero se siguen comprobando los demás para devolver todos los errores.
 */
public final class ExtractionEditor {

    /** Componentes de la raíz que no son datos del documento. */
    private static final String FORMAT_ISSUES = "formatIssues";
    private static final Set<String> NOT_EDITABLE = Set.of("metadata", FORMAT_ISSUES);

    private ExtractionResult extraction;
    private Set<FieldPath> corrected = new HashSet<>();

    public ExtractionEditor(ExtractionResult original) {
        this.extraction = original;
    }

    /** Resultado de una lista de cambios: los cambios aplicados o, si hay algún error, todos los errores. */
    public record Outcome(List<AppliedChange> applied, List<ReviewError> errors) {

        public Outcome {
            applied = List.copyOf(applied);
            errors = List.copyOf(errors);
        }
    }

    /** Extracción con los cambios aplicados hasta ahora. */
    public ExtractionResult extraction() {
        return extraction;
    }

    /** Rutas de los campos corregidos, en el orden de los campos. */
    public List<String> correctedPaths() {
        List<FieldPath> leaves = new ArrayList<>();
        collectLeaves(extraction, new FieldPath(List.of()), leaves);
        return leaves.stream().filter(corrected::contains).map(FieldPath::toString).toList();
    }

    /** Aplica todos los cambios o, si alguno no es válido, ninguno. */
    public Outcome apply(List<Change> changes) {
        ExtractionResult extractionBefore = extraction;
        Set<FieldPath> correctedBefore = new HashSet<>(corrected);
        List<AppliedChange> applied = new ArrayList<>();
        List<ReviewError> errors = new ArrayList<>();
        for (int i = 0; i < changes.size(); i++) {
            try {
                applied.add(apply(changes.get(i)));
            } catch (InvalidChangeException e) {
                errors.add(new ReviewError("changes[" + i + "]." + e.part, e.code));
            }
        }
        if (!errors.isEmpty()) {
            extraction = extractionBefore;
            corrected = correctedBefore;
            return new Outcome(List.of(), errors);
        }
        return new Outcome(applied, List.of());
    }

    private AppliedChange apply(Change change) {
        FieldPath path = FieldPath.parse(change.path()).orElseThrow(InvalidChangeException::unknownPath);
        return switch (change.op()) {
            case SET -> set(path, change.value());
            case ADD -> add(path);
            case REMOVE -> remove(path);
        };
    }

    private AppliedChange set(FieldPath path, String text) {
        Node node = find(path);
        if (!(node.value() instanceof ExtractedField<?> previous)) {
            throw InvalidChangeException.unknownPath();
        }
        Object value = null;
        if (text != null) {
            ValueFormat.Parsed parsed = ValueFormat.of(node.component()).parse(text);
            if (parsed.error() != null) {
                throw new InvalidChangeException("value", parsed.error());
            }
            value = parsed.value();
        }
        ExtractedField<?> field = value == null ? ExtractedField.absent() : new ExtractedField<>(value, null, null);
        replace(path, field);
        corrected.add(path);
        rewriteIssues(issue -> issue.contains(path) ? Optional.empty() : Optional.of(issue));
        return new AppliedChange(ChangeOperation.SET, path.toString(), ValueFormat.canonical(previous.value()),
                ValueFormat.canonical(value), null);
    }

    private AppliedChange add(FieldPath path) {
        Node node = find(path);
        if (!(node.value() instanceof List<?> list)) {
            throw InvalidChangeException.unknownPath();
        }
        Class<?> entryType =
                (Class<?>) ((ParameterizedType) node.component().getGenericType()).getActualTypeArguments()[0];
        List<Object> entries = new ArrayList<>(list);
        entries.add(emptyEntry(entryType));
        replace(path, entries);
        rewriteIssues(issue -> issue.equals(path) ? Optional.empty() : Optional.of(issue));
        return new AppliedChange(ChangeOperation.ADD, path.toString(), null, null, null);
    }

    private AppliedChange remove(FieldPath path) {
        Node node = find(path);
        if (!(path.elements().getLast() instanceof Integer index) || !(node.value() instanceof Record entry)) {
            throw InvalidChangeException.unknownPath();
        }
        FieldPath listPath = new FieldPath(path.elements().subList(0, path.elements().size() - 1));
        List<Object> entries = new ArrayList<>((List<?>) find(listPath).value());
        entries.remove(index.intValue());
        replace(listPath, entries);
        Set<FieldPath> shifted = new HashSet<>();
        corrected.forEach(leaf -> leaf.afterRemoving(path).ifPresent(shifted::add));
        corrected = shifted;
        rewriteIssues(issue -> issue.afterRemoving(path));
        return new AppliedChange(ChangeOperation.REMOVE, path.toString(), null, null, contentOf(entry));
    }

    /** Contenido de una entrada: nombre de cada campo a su valor canónico, o {@code null} si está ausente. */
    private static Map<String, String> contentOf(Record entry) {
        Map<String, String> content = new LinkedHashMap<>();
        for (RecordComponent component : entry.getClass().getRecordComponents()) {
            ExtractedField<?> field = (ExtractedField<?>) read(component, entry);
            content.put(component.getName(), ValueFormat.canonical(field.value()));
        }
        return content;
    }

    /** Cambia la ruta de cada incidencia de formato, o la quita si la función devuelve vacío. */
    private void rewriteIssues(Function<FieldPath, Optional<FieldPath>> rewrite) {
        List<FormatIssue> issues = new ArrayList<>();
        for (FormatIssue issue : extraction.formatIssues()) {
            FieldPath path = FieldPath.parse(issue.path()).orElseThrow(
                    () -> new IllegalStateException("incidencia de formato con una ruta no válida"));
            rewrite.apply(path).ifPresent(newPath -> issues.add(
                    new FormatIssue(newPath.toString(), issue.rawValue(), issue.page(), issue.quote())));
        }
        extraction = (ExtractionResult) withComponent((Record) extraction, FORMAT_ISSUES, issues);
    }

    // --- Recorrido de los records ---

    /** Valor de una ruta y el componente que lo declara (en una entrada, el de su lista). */
    private record Node(Object value, RecordComponent component) {}

    private Node find(FieldPath path) {
        Node node = new Node(extraction, null);
        for (Object element : path.elements()) {
            node = step(node, element);
        }
        return node;
    }

    private static Node step(Node node, Object element) {
        if (element instanceof Integer index) {
            if (node.value() instanceof List<?> list && index < list.size()) {
                return new Node(list.get(index), node.component());
            }
        } else if (node.value() instanceof Record record && !(record instanceof ExtractedField<?>)) {
            for (RecordComponent component : editableComponents(record)) {
                if (component.getName().equals(element)) {
                    return new Node(read(component, record), component);
                }
            }
        }
        throw InvalidChangeException.unknownPath();
    }

    private static List<RecordComponent> editableComponents(Record record) {
        return Arrays.stream(record.getClass().getRecordComponents())
                .filter(component -> !(record instanceof ExtractionResult)
                        || !NOT_EDITABLE.contains(component.getName()))
                .toList();
    }

    private static void collectLeaves(Object value, FieldPath path, Collection<FieldPath> out) {
        switch (value) {
            case ExtractedField<?> field -> out.add(path);
            case List<?> list -> {
                for (int i = 0; i < list.size(); i++) {
                    collectLeaves(list.get(i), path.child(i), out);
                }
            }
            case Record record -> editableComponents(record).forEach(component ->
                    collectLeaves(read(component, record), path.child(component.getName()), out));
            default -> throw new IllegalStateException("tipo no previsto en " + path + ": " + value.getClass());
        }
    }

    /** Cambia el valor de una ruta que existe, copiando los records y las listas que la contienen. */
    private void replace(FieldPath path, Object value) {
        extraction = (ExtractionResult) replaced(extraction, path.elements(), value);
    }

    private static Object replaced(Object node, List<Object> path, Object value) {
        if (path.isEmpty()) {
            return value;
        }
        List<Object> rest = path.subList(1, path.size());
        if (path.getFirst() instanceof Integer index) {
            List<Object> entries = new ArrayList<>((List<?>) node);
            entries.set(index, replaced(entries.get(index), rest, value));
            return entries;
        }
        Record record = (Record) node;
        String name = (String) path.getFirst();
        for (RecordComponent component : record.getClass().getRecordComponents()) {
            if (component.getName().equals(name)) {
                return withComponent(record, name, replaced(read(component, record), rest, value));
            }
        }
        throw new IllegalStateException("el componente no existe: " + name);
    }

    private static Record withComponent(Record record, String name, Object value) {
        return create(record.getClass(), component ->
                component.getName().equals(name) ? value : read(component, record));
    }

    /** Entrada de una lista con todos sus campos ausentes. */
    private static Record emptyEntry(Class<?> type) {
        return create(type, component -> ExtractedField.absent());
    }

    private static Record create(Class<?> type, Function<RecordComponent, Object> values) {
        RecordComponent[] components = type.getRecordComponents();
        Class<?>[] types = Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new);
        Object[] arguments = Arrays.stream(components).map(values).toArray();
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(types);
            return (Record) constructor.newInstance(arguments);
        } catch (NoSuchMethodException | InstantiationException | IllegalAccessException
                | InvocationTargetException e) {
            throw new IllegalStateException("no se pudo crear " + type.getSimpleName(), e);
        }
    }

    private static Object read(RecordComponent component, Record record) {
        try {
            return component.getAccessor().invoke(record);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("no se pudo leer " + component.getName(), e);
        }
    }

    /** Cambio no válido: qué parte falla y por qué. No sale de esta clase. */
    private static final class InvalidChangeException extends RuntimeException {

        private final String part;
        private final ReviewErrorCode code;

        InvalidChangeException(String part, ReviewErrorCode code) {
            super("cambio no válido", null, false, false);
            this.part = part;
            this.code = code;
        }

        static InvalidChangeException unknownPath() {
            return new InvalidChangeException("path", ReviewErrorCode.UNKNOWN_PATH);
        }
    }
}
