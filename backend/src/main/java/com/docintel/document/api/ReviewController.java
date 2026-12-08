package com.docintel.document.api;

import com.docintel.document.DocumentService;
import com.docintel.document.StoredDocument;
import com.docintel.review.Review;
import com.docintel.review.ReviewResult;
import com.docintel.review.ReviewService;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Acciones de revisión de un documento guardado, a través de {@link ReviewService}: corregir, aprobar y rechazar. Si la
 * acción se aplica, responde 200 con el documento completo, igual que su {@code GET}; si no, lanza una excepción propia
 * que {@link DocumentApiExceptionHandler} convierte en Problem Details.
 *
 * <p>Solo acepta {@code application/json}, lo que también impide que otra web abierta en el navegador envíe un
 * formulario a la API local. El cuerpo se lee y se valida antes de buscar el documento, así que un 415 y un 400 van
 * antes que un 404. No llama al LLM ni registra nada en el log.
 */
@RestController
@RequestMapping(path = "/api/documents/{id}/review", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
public class ReviewController {

    private final DocumentService documentService;
    private final ReviewService reviewService;
    private final ApiMessages messages;

    public ReviewController(DocumentService documentService, ReviewService reviewService,
            MessageSource messageSource) {
        this.documentService = Objects.requireNonNull(documentService, "documentService");
        this.reviewService = Objects.requireNonNull(reviewService, "reviewService");
        this.messages = new ApiMessages(Objects.requireNonNull(messageSource, "messageSource"));
    }

    @PostMapping("/corrections")
    public ResponseEntity<DocumentResponse> correct(@PathVariable("id") String id,
            @Valid @RequestBody ReviewRequest.Correction request) {
        UUID uuid = DocumentController.parseId(id);
        return respond(uuid, reviewService.correct(uuid, request.version(), request.reviewer(), request.toChanges()));
    }

    @PostMapping("/approval")
    public ResponseEntity<DocumentResponse> approve(@PathVariable("id") String id,
            @Valid @RequestBody ReviewRequest.Decision request) {
        UUID uuid = DocumentController.parseId(id);
        return respond(uuid, reviewService.approve(uuid, request.version(), request.reviewer(), request.reason()));
    }

    @PostMapping("/rejection")
    public ResponseEntity<DocumentResponse> reject(@PathVariable("id") String id,
            @Valid @RequestBody ReviewRequest.Decision request) {
        UUID uuid = DocumentController.parseId(id);
        return respond(uuid, reviewService.reject(uuid, request.version(), request.reviewer(), request.reason()));
    }

    private ResponseEntity<DocumentResponse> respond(UUID id, ReviewResult result) {
        return switch (result) {
            case ReviewResult.Applied applied -> ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(response(id, applied.review()));
            case ReviewResult.NotFound notFound -> throw new DocumentNotFoundException();
            case ReviewResult.Closed closed ->
                    throw new ReviewConflictException(ReviewConflictException.Reason.CLOSED);
            case ReviewResult.WithoutExtraction withoutExtraction ->
                    throw new ReviewConflictException(ReviewConflictException.Reason.WITHOUT_EXTRACTION);
            case ReviewResult.VersionConflict conflict ->
                    throw new ReviewConflictException(ReviewConflictException.Reason.VERSION);
            case ReviewResult.Invalid invalid -> throw new InvalidReviewException(invalid.errors());
        };
    }

    private DocumentResponse response(UUID id, Review review) {
        StoredDocument document = documentService.find(id).orElseThrow(DocumentNotFoundException::new);
        return DocumentResponseMapper.toResponse(document, review, messages, LocaleContextHolder.getLocale());
    }
}
