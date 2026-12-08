package com.docintel.review;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.review.internal.ExtractionEditor;
import com.docintel.review.internal.TextRules;
import com.docintel.validation.DeliveryNoteValidator;
import com.docintel.validation.InvoiceValidator;
import com.docintel.validation.ValidationReport;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Revisión humana de los documentos, sin dependencias de Spring y sin llamar al LLM.
 *
 * <p>Los datos actuales no se guardan: se calculan aplicando todas las correcciones, en orden, sobre la extracción
 * original, que no cambia nunca. Si hay alguna corrección, se vuelve a validar; si no, vale la validación original.
 *
 * <p>Cada acción se comprueba en este orden y responde con lo primero que falla: el documento existe, no está cerrado,
 * tiene extracción (salvo al rechazar), la versión es la actual y, todos a la vez, los datos enviados.
 *
 * <p>Registra una línea por acción guardada, con el id y el tipo; nunca el nombre, el motivo, las rutas ni los valores.
 */
public final class ReviewService {

    static final int MAX_REVIEWER_LENGTH = 80;
    static final int MAX_REASON_LENGTH = 500;
    static final int MAX_CHANGES = 100;

    private static final Logger LOG = LoggerFactory.getLogger(ReviewService.class);

    private final ReviewRepository repository;
    private final Clock clock;
    private final InvoiceValidator invoiceValidator = new InvoiceValidator();
    private final DeliveryNoteValidator deliveryNoteValidator = new DeliveryNoteValidator();

    public ReviewService(ReviewRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Revisión actual del documento con ese id, o vacío si no existe. */
    public Optional<Review> find(UUID id) {
        return repository.find(Objects.requireNonNull(id, "id")).map(this::toReview);
    }

    /**
     * Corrige los datos actuales: todos los cambios o ninguno. No aprueba ni rechaza el documento.
     *
     * @param version versión que la persona estaba viendo
     * @param reviewer nombre de quien corrige
     * @param changes de 1 a 100 cambios, que se aplican en orden
     */
    public ReviewResult correct(UUID id, int version, String reviewer, List<Change> changes) {
        Objects.requireNonNull(changes, "changes");
        return act(id, version, true, review -> {
            List<ReviewError> errors = new ArrayList<>();
            String checkedReviewer = reviewer(reviewer, errors);
            List<AppliedChange> applied = List.of();
            if (changes.isEmpty()) {
                errors.add(new ReviewError("changes", ReviewErrorCode.REQUIRED));
            } else if (changes.size() > MAX_CHANGES) {
                errors.add(new ReviewError("changes", ReviewErrorCode.TOO_MANY));
            } else {
                ExtractionEditor.Outcome outcome = editorOf(review).apply(changes);
                errors.addAll(outcome.errors());
                applied = outcome.applied();
            }
            return new Draft(ReviewActionType.CORRECTION, checkedReviewer, null, applied, errors);
        });
    }

    /** Aprueba el documento con sus datos actuales. El motivo es obligatorio si tienen algún hallazgo {@code ERROR}. */
    public ReviewResult approve(UUID id, int version, String reviewer, String reason) {
        return act(id, version, true, review -> {
            List<ReviewError> errors = new ArrayList<>();
            String checkedReviewer = reviewer(reviewer, errors);
            String checkedReason = reason(reason, toReview(review).hasErrors(), errors);
            return new Draft(ReviewActionType.APPROVAL, checkedReviewer, checkedReason, List.of(), errors);
        });
    }

    /** Rechaza el documento, también si no tiene extracción. El motivo es obligatorio. */
    public ReviewResult reject(UUID id, int version, String reviewer, String reason) {
        return act(id, version, false, review -> {
            List<ReviewError> errors = new ArrayList<>();
            String checkedReviewer = reviewer(reviewer, errors);
            String checkedReason = reason(reason, true, errors);
            return new Draft(ReviewActionType.REJECTION, checkedReviewer, checkedReason, List.of(), errors);
        });
    }

    /** Acción con sus datos ya comprobados, o con los errores encontrados. */
    private record Draft(ReviewActionType type, String reviewer, String reason, List<AppliedChange> changes,
            List<ReviewError> errors) {}

    /** Comprueba los datos enviados contra lo guardado. */
    @FunctionalInterface
    private interface Check {

        Draft check(ReviewRecord saved);
    }

    private ReviewResult act(UUID id, int version, boolean needsExtraction, Check check) {
        ReviewRecord saved = repository.find(Objects.requireNonNull(id, "id")).orElse(null);
        if (saved == null) {
            return new ReviewResult.NotFound();
        }
        if (saved.status().closed()) {
            return new ReviewResult.Closed();
        }
        if (needsExtraction && saved.extraction().isEmpty()) {
            return new ReviewResult.WithoutExtraction();
        }
        if (saved.version() != version) {
            return new ReviewResult.VersionConflict();
        }
        Draft draft = check.check(saved);
        if (!draft.errors().isEmpty()) {
            return new ReviewResult.Invalid(draft.errors());
        }
        ReviewAction action = new ReviewAction(version + 1, draft.type(), draft.reviewer(), draft.reason(),
                clock.instant().truncatedTo(ChronoUnit.MICROS), draft.changes());
        // El estado sale de los datos que deja la acción: una corrección puede introducir un error.
        Review current = toReview(saved.with(action, saved.status()));
        ReviewStatus newStatus = switch (draft.type()) {
            case CORRECTION -> current.hasErrors() ? ReviewStatus.PENDING : saved.status();
            case APPROVAL -> ReviewStatus.APPROVED;
            case REJECTION -> ReviewStatus.REJECTED;
        };
        try {
            repository.append(id, version, action, newStatus);
        } catch (ReviewVersionConflictException e) {
            return new ReviewResult.VersionConflict();
        }
        LOG.info("Revisión registrada: id={}, acción={}", id, action.type());
        return new ReviewResult.Applied(new Review(newStatus, current.version(), current.extraction(),
                current.validation(), current.correctedPaths(), current.history()));
    }

    private static String reviewer(String reviewer, List<ReviewError> errors) {
        TextRules.Checked checked = TextRules.check(reviewer, MAX_REVIEWER_LENGTH);
        if (checked.error() != null) {
            errors.add(new ReviewError("reviewer", checked.error()));
        }
        return checked.value();
    }

    /** Motivo sin espacios exteriores; en blanco cuenta como ausente, que solo es un error si es obligatorio. */
    private static String reason(String reason, boolean required, List<ReviewError> errors) {
        TextRules.Checked checked = TextRules.check(reason, MAX_REASON_LENGTH);
        if (checked.error() != null && (required || checked.error() != ReviewErrorCode.REQUIRED)) {
            errors.add(new ReviewError("reason", checked.error()));
        }
        return checked.value();
    }

    private Review toReview(ReviewRecord saved) {
        boolean corrected = saved.history().stream().anyMatch(action -> action.type() == ReviewActionType.CORRECTION);
        if (!corrected) {
            return new Review(saved.status(), saved.version(), saved.extraction(), saved.validation(), List.of(),
                    saved.history());
        }
        ExtractionEditor editor = editorOf(saved);
        List<String> correctedPaths = editor.correctedPaths();
        return new Review(saved.status(), saved.version(), Optional.of(editor.extraction()),
                Optional.of(validate(editor.extraction(), saved.pageTexts(), new HashSet<>(correctedPaths))),
                correctedPaths, saved.history());
    }

    /** Editor con los datos actuales: la extracción original y todas las correcciones del historial, en orden. */
    private static ExtractionEditor editorOf(ReviewRecord saved) {
        ExtractionEditor editor = new ExtractionEditor(saved.extraction().orElseThrow());
        for (ReviewAction action : saved.history()) {
            List<Change> changes = action.changes().stream()
                    .map(change -> new Change(change.op(), change.path(), change.newValue())).toList();
            if (!editor.apply(changes).errors().isEmpty()) {
                throw new IllegalStateException("la corrección guardada con la versión " + action.version()
                        + " no se puede aplicar");
            }
        }
        return editor;
    }

    private ValidationReport validate(ExtractionResult extraction, Map<Integer, String> pageTexts,
            Set<String> correctedPaths) {
        return switch (extraction) {
            case InvoiceExtraction invoice -> invoiceValidator.validate(invoice, pageTexts, correctedPaths);
            case DeliveryNoteExtraction note -> deliveryNoteValidator.validate(note, pageTexts, correctedPaths);
        };
    }
}
