package com.docintel.document.api;

import com.docintel.document.DocumentService;
import com.docintel.document.StoredDocument;
import com.docintel.document.SubmissionResult;
import java.io.IOException;
import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * API REST síncrona de documentos, a través de {@link DocumentService}:
 *
 * <ul>
 *   <li>{@code POST /api/documents} recibe un PDF en la parte {@code file} de un {@code multipart/form-data}. Un
 *       documento nuevo responde 201 con {@code Location: /api/documents/{id}}; uno ya guardado (mismo SHA-256), 200
 *       con el documento guardado y sin volver a procesarlo. Un PDF rechazado o un fallo del LLM se traducen a
 *       excepciones propias que {@link DocumentApiExceptionHandler} convierte en Problem Details.
 *   <li>{@code GET /api/documents/{id}} devuelve el documento guardado con el mismo cuerpo; un id que no es un UUID o
 *       que no existe da 404 {@code document-not-found}.
 * </ul>
 *
 * <p>Los mensajes de la respuesta salen en el idioma de la petición ({@link LocaleContextHolder#getLocale()},
 * resuelto por {@link ApiLocaleResolver}), generados a partir de los códigos y argumentos guardados. El controlador
 * no abre transacciones ni registra nada en el log.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    static final String PATH = "/api/documents/";

    private final DocumentService service;
    private final ApiMessages messages;

    public DocumentController(DocumentService service, MessageSource messageSource) {
        this.service = Objects.requireNonNull(service, "service");
        this.messages = new ApiMessages(Objects.requireNonNull(messageSource, "messageSource"));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentResponse> process(@RequestPart("file") MultipartFile file) throws IOException {
        SubmissionResult result = service.submit(file.getBytes(), file.getOriginalFilename());
        return switch (result) {
            case SubmissionResult.Created created -> ResponseEntity
                    .created(URI.create(PATH + created.document().id()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(response(created.document()));
            case SubmissionResult.Duplicate duplicate -> ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(response(duplicate.document()));
            case SubmissionResult.Rejected rejected -> throw new DocumentRejectedException(rejected.result().code());
            case SubmissionResult.Failed failed ->
                    throw new LlmFailureException(failed.result().stage(), failed.result().reason());
        };
    }

    /** La variable se recibe como texto: un id que no es un UUID se trata como inexistente (404), no como un 500. */
    @GetMapping(path = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentResponse> get(@PathVariable("id") String id) {
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new DocumentNotFoundException();
        }
        StoredDocument document = service.find(uuid).orElseThrow(DocumentNotFoundException::new);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(response(document));
    }

    private DocumentResponse response(StoredDocument document) {
        return DocumentResponseMapper.toResponse(document, messages, LocaleContextHolder.getLocale());
    }
}
