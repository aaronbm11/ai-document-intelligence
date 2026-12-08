package com.docintel.document.api;

import com.docintel.document.DocumentContent;
import com.docintel.document.DocumentService;
import com.docintel.document.StoredDocument;
import com.docintel.document.SubmissionResult;
import com.docintel.review.Review;
import com.docintel.review.ReviewService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

/**
 * API REST de documentos, a través de {@link DocumentService} y, para el campo {@code review} de las
 * respuestas, de {@link ReviewService}. Las acciones de revisión están en {@link ReviewController}.
 *
 * <ul>
 *   <li>{@code POST /api/documents} recibe un PDF en la parte {@code file} de un {@code multipart/form-data}. Un
 *       documento nuevo responde 201 con {@code Location: /api/documents/{id}}; uno ya guardado (mismo SHA-256), 200
 *       con el documento guardado y sin volver a procesarlo. Un PDF rechazado o un fallo del LLM se traducen a
 *       excepciones propias que {@link DocumentApiExceptionHandler} convierte en Problem Details.
 *   <li>La misma subida, si {@code Accept} prefiere {@code text/event-stream}, responde 200 con un flujo de eventos: un
 *       {@code step} al empezar cada paso y, al final, un único {@code document} o {@code error}. Sin {@code Accept}, o
 *       si admite cualquier formato, responde con JSON. El flujo se escribe en el hilo de la petición
 *       ({@link ProgressStream}) y, si el cliente se desconecta, el procesado termina y guarda el documento.
 *   <li>{@code GET /api/documents/{id}} devuelve el documento guardado con el mismo cuerpo; un id que no es un UUID o
 *       que no existe da 404 {@code document-not-found}.
 *   <li>{@code GET /api/documents} devuelve la lista paginada, con un filtro opcional por estado de revisión.
 *   <li>{@code GET /api/documents/{id}/content} devuelve el PDF original, sea cual sea {@code Accept}.
 * </ul>
 *
 * <p>Los mensajes de la respuesta salen en el idioma de la petición ({@link LocaleContextHolder#getLocale()},
 * resuelto por {@link ApiLocaleResolver}), generados a partir de los códigos y argumentos guardados. El controlador
 * no abre transacciones ni registra nada en el log; los errores del flujo los registra el advice.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    static final String PATH = "/api/documents/";

    private final DocumentService service;
    private final ReviewService reviewService;
    private final ApiMessages messages;
    private final DocumentApiExceptionHandler errors;
    private final JsonMapper mapper;

    public DocumentController(DocumentService service, ReviewService reviewService, MessageSource messageSource,
            DocumentApiExceptionHandler errors, JsonMapper mapper) {
        this.service = Objects.requireNonNull(service, "service");
        this.reviewService = Objects.requireNonNull(reviewService, "reviewService");
        this.messages = new ApiMessages(Objects.requireNonNull(messageSource, "messageSource"));
        this.errors = Objects.requireNonNull(errors, "errors");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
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

    /**
     * Subida con avisos. Lo que falla antes de abrir el flujo pasa por el advice, con su código HTTP. Después,
     * cualquier fallo, también un {@link Error} de Java, va en el evento {@code error}. El evento final se genera
     * entero antes de escribirlo, así que nunca hay dos.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public void processWithProgress(@RequestPart("file") MultipartFile file, WebRequest request,
            HttpServletResponse response) throws IOException {
        byte[] content = file.getBytes();
        ProgressStream stream = ProgressStream.open(response, mapper);
        ProgressStream.Event last;
        try {
            last = finalEvent(service.submit(content, file.getOriginalFilename(), stream), stream);
        } catch (Exception e) {
            last = stream.error(errors.problemOf(e, request));
        } catch (Error e) {
            // Igual que DispatcherServlet con la respuesta JSON, para que el error y su registro sean los mismos.
            last = stream.error(errors.problemOf(new ServletException(e), request));
        }
        stream.send(last);
    }

    private ProgressStream.Event finalEvent(SubmissionResult result, ProgressStream stream) {
        return switch (result) {
            case SubmissionResult.Created created ->
                    stream.document(PATH + created.document().id(), response(created.document()));
            case SubmissionResult.Duplicate duplicate -> stream.document(null, response(duplicate.document()));
            case SubmissionResult.Rejected rejected -> throw new DocumentRejectedException(rejected.result().code());
            case SubmissionResult.Failed failed ->
                    throw new LlmFailureException(failed.result().stage(), failed.result().reason());
        };
    }

    @GetMapping(path = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentResponse> get(@PathVariable("id") String id) {
        StoredDocument document = service.find(parseId(id)).orElseThrow(DocumentNotFoundException::new);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(response(document));
    }

    /** Los parámetros se reciben como texto y los valida {@link DocumentListQuery}: uno no válido da 400. */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentListResponse> list(
            @RequestParam(name = "reviewStatus", required = false) String reviewStatus,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "size", required = false) String size) {
        DocumentListQuery query = DocumentListQuery.parse(reviewStatus, page, size);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(DocumentListResponse.of(
                service.list(query.reviewStatus(), query.page(), query.size())));
    }

    /**
     * El PDF viene de fuera y el navegador lo muestra: tipo fijo, sin dejar que lo interprete como otra cosa
     * ({@code nosniff}) y con el nombre saneado. Sin {@code produces}, para no mirar {@code Accept}.
     */
    @GetMapping(path = "/{id}/content")
    public ResponseEntity<byte[]> content(@PathVariable("id") String id) {
        DocumentContent content = service.findContent(parseId(id)).orElseThrow(DocumentNotFoundException::new);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, PdfContentDisposition.header(content.fileName()))
                .body(content.content());
    }

    /** El id se recibe como texto: uno que no es un UUID se trata como inexistente (404), no como un 500. */
    static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new DocumentNotFoundException();
        }
    }

    private DocumentResponse response(StoredDocument document) {
        Review review = reviewService.find(document.id()).orElseThrow(DocumentNotFoundException::new);
        return DocumentResponseMapper.toResponse(document, review, messages, LocaleContextHolder.getLocale());
    }
}
