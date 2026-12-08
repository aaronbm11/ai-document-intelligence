package com.docintel.document.api;

import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.processing.RejectionCode;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Convierte los errores de la API en Problem Details (RFC 9457, {@code application/problem+json}) con un {@code type}
 * estable {@code urn:docintel:problem:<slug>}, {@code instance} igual a la ruta y {@code title} y {@code detail} fijos
 * de cada {@code type} en el idioma de la respuesta, resueltos con {@link ApiMessages} (claves
 * {@code problem.<slug>.title} y {@code problem.<slug>.detail}). El idioma se lee con
 * {@link LocaleContextHolder#getLocale()}, que {@code DispatcherServlet} rellena con {@link ApiLocaleResolver}. Nunca
 * copia el mensaje de una excepción, el del procesado ni el del proveedor del LLM.
 *
 * <ul>
 *   <li>Falta la parte {@code file} o multipart mal formado: 400 {@code invalid-request}.
 *   <li>Ruta inexistente: 404 {@code not-found}.
 *   <li>Documento inexistente o id que no es un UUID: 404 {@code document-not-found}.
 *   <li>Método no admitido: 405 {@code method-not-allowed}, con la cabecera {@code Allow}.
 *   <li>{@code Accept} sin ningún formato de la ruta: 406 {@code not-acceptable}.
 *   <li>Petición que no es {@code multipart/form-data}: 415 {@code unsupported-media-type}; en las rutas que esperan
 *       JSON, 415 {@code json-required}.
 *   <li>Cuerpo JSON mal formado o con otra forma: 400 {@code invalid-json}.
 *   <li>Parámetro de la lista no válido: 400 {@code invalid-parameter}.
 *   <li>Acción de revisión no permitida ahora: 409 {@code review-closed}, {@code document-without-extraction} o
 *       {@code version-conflict}.
 *   <li>Datos de una acción de revisión no válidos: 422 {@code invalid-review} con {@code errors}.
 *   <li>Fichero por encima del límite o rechazo {@code TOO_LARGE}: 413 {@code file-too-large} con {@code code}.
 *   <li>Otros rechazos del PDF: 422 {@code file-<código>} con {@code code}.
 *   <li>Fallos del LLM: 502, 503 o 504 {@code llm-<motivo>} con {@code stage}, {@code reason} y {@code retryable}, y
 *       {@code Retry-After: 30} si es reintentable.
 *   <li>Cualquier otra excepción: 500 {@code internal-error}; el log solo registra el nombre de su clase.
 * </ul>
 *
 * <p>Todas las respuestas, también las de los métodos heredados que se sobrescriben, pasan por {@code respond}, que
 * fija {@code Content-Type: application/problem+json}. La excepción es el flujo de eventos de una subida, que ya está
 * abierto cuando falla el procesado: envía el Problem Details de {@link #problemOf} en su evento {@code error}.
 */
@RestControllerAdvice
public class DocumentApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** Prefijo de los {@code type}. */
    static final String TYPE_PREFIX = "urn:docintel:problem:";
    /** Segundos de la cabecera {@code Retry-After} en los fallos reintentables. */
    static final String RETRY_AFTER_SECONDS = "30";

    private static final Logger LOG = LoggerFactory.getLogger(DocumentApiExceptionHandler.class);

    private final ApiMessages messages;

    public DocumentApiExceptionHandler(MessageSource messageSource) {
        this.messages = new ApiMessages(Objects.requireNonNull(messageSource, "messageSource"));
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestPart(MissingServletRequestPartException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(problem(HttpStatus.BAD_REQUEST, "invalid-request", request), headers);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String slug = ex.getSupportedMediaTypes().contains(MediaType.APPLICATION_JSON)
                ? "json-required" : "unsupported-media-type";
        return respondAny(problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, slug, request), headers);
    }

    /** JSON mal formado o con claves o tipos que no son los de la operación. El mensaje de Jackson repite los datos. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(problem(HttpStatus.BAD_REQUEST, "invalid-json", request), headers);
    }

    /** JSON sin un dato obligatorio o con uno fuera de rango. El mensaje de Bean Validation repite los datos. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(problem(HttpStatus.BAD_REQUEST, "invalid-json", request), headers);
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(tooLarge(request), headers);
    }

    /** Ruta inexistente (con el manejador de recursos estáticos activo, que es lo habitual): 404 {@code not-found}. */
    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(NoResourceFoundException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(problem(HttpStatus.NOT_FOUND, "not-found", request), headers);
    }

    /** Ruta inexistente si algún día se desactiva el manejador de recursos estáticos: 404 {@code not-found}. */
    @Override
    protected ResponseEntity<Object> handleNoHandlerFoundException(NoHandlerFoundException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(problem(HttpStatus.NOT_FOUND, "not-found", request), headers);
    }

    /** Método no admitido en una ruta existente: 405 {@code method-not-allowed}, con la cabecera {@code Allow}. */
    @Override
    protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(HttpRequestMethodNotSupportedException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(problem(HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed", request), headers);
    }

    /**
     * {@code Accept} sin ningún formato de la ruta: 406 {@code not-acceptable}. Lo decide el mapeo de la petición
     * ({@code produces}), antes de invocar al controlador, así que no se procesa el PDF ni se llama al LLM.
     */
    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respondAny(problem(HttpStatus.NOT_ACCEPTABLE, "not-acceptable", request), headers);
    }

    /** Multipart mal formado (con Tomcat real llega como {@link MultipartException} genérica). */
    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ProblemDetail> handleMultipart(MultipartException ex, WebRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "invalid-request", request), new HttpHeaders());
    }

    /**
     * Problem Details de un fallo al procesar una subida, el mismo en la respuesta JSON y en el flujo de eventos. Un
     * fallo no previsto es un {@code internal-error} y se registra aquí, solo con el nombre de su clase.
     */
    ProblemDetail problemOf(Exception ex, WebRequest request) {
        return switch (ex) {
            case DocumentRejectedException rejected -> rejected(rejected.code(), request);
            case LlmFailureException failure -> llmFailure(failure, request);
            case DocumentNotFoundException notFound -> problem(HttpStatus.NOT_FOUND, "document-not-found", request);
            default -> {
                LOG.error("Error interno al procesar la petición: {}", ex.getClass().getName());
                yield problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", request);
            }
        };
    }

    @ExceptionHandler(DocumentRejectedException.class)
    ResponseEntity<ProblemDetail> handleRejected(DocumentRejectedException ex, WebRequest request) {
        return respond(problemOf(ex, request), new HttpHeaders());
    }

    @ExceptionHandler(DocumentNotFoundException.class)
    ResponseEntity<ProblemDetail> handleDocumentNotFound(DocumentNotFoundException ex, WebRequest request) {
        return respond(problemOf(ex, request), new HttpHeaders());
    }

    @ExceptionHandler(InvalidParameterException.class)
    ResponseEntity<ProblemDetail> handleInvalidParameter(InvalidParameterException ex, WebRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "invalid-parameter", request), new HttpHeaders());
    }

    @ExceptionHandler(ReviewConflictException.class)
    ResponseEntity<ProblemDetail> handleReviewConflict(ReviewConflictException ex, WebRequest request) {
        return respond(problem(HttpStatus.CONFLICT, ex.reason().slug(), request), new HttpHeaders());
    }

    @ExceptionHandler(InvalidReviewException.class)
    ResponseEntity<ProblemDetail> handleInvalidReview(InvalidReviewException ex, WebRequest request) {
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "invalid-review", request);
        Locale locale = LocaleContextHolder.getLocale();
        problem.setProperty("errors", ex.errors().stream()
                .map(error -> new FieldError(error.field(), error.code().name(),
                        messages.reviewError(error.code(), locale)))
                .toList());
        return respond(problem, new HttpHeaders());
    }

    /** Elemento de {@code errors}; no lleva el valor enviado. */
    record FieldError(String field, String code, String message) {}

    @ExceptionHandler(LlmFailureException.class)
    ResponseEntity<ProblemDetail> handleLlmFailure(LlmFailureException ex, WebRequest request) {
        HttpHeaders headers = new HttpHeaders();
        if (ex.reason().retryable()) {
            headers.set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        }
        return respond(problemOf(ex, request), headers);
    }

    /** Error no previsto: 500 genérico, sin detalles internos; el log solo lleva el nombre de la clase. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, WebRequest request) {
        return respond(problemOf(ex, request), new HttpHeaders());
    }

    /** Estado HTTP de cada motivo de fallo del LLM. */
    static HttpStatus statusOf(ExtractionFailureReason reason) {
        return switch (reason) {
            case NOT_CONFIGURED, RATE_LIMITED, PROVIDER_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case AUTHENTICATION_FAILED, REQUEST_REJECTED, TRUNCATED, REFUSED, EMPTY_RESPONSE, INVALID_RESPONSE ->
                    HttpStatus.BAD_GATEWAY;
        };
    }

    private ProblemDetail rejected(RejectionCode code, WebRequest request) {
        if (code == RejectionCode.TOO_LARGE) {
            return tooLarge(request);
        }
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "file-" + kebab(code.name()), request);
        problem.setProperty("code", code.name());
        return problem;
    }

    private ProblemDetail llmFailure(LlmFailureException ex, WebRequest request) {
        ExtractionFailureReason reason = ex.reason();
        ProblemDetail problem = problem(statusOf(reason), "llm-" + kebab(reason.name()), request);
        problem.setProperty("stage", ex.stage().name());
        problem.setProperty("reason", reason.name());
        problem.setProperty("retryable", reason.retryable());
        return problem;
    }

    private ProblemDetail tooLarge(WebRequest request) {
        ProblemDetail problem = problem(HttpStatus.CONTENT_TOO_LARGE, "file-too-large", request);
        problem.setProperty("code", RejectionCode.TOO_LARGE.name());
        return problem;
    }

    private ProblemDetail problem(HttpStatus status, String slug, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setType(URI.create(TYPE_PREFIX + slug));
        Locale locale = LocaleContextHolder.getLocale();
        problem.setTitle(messages.problemTitle(slug, locale));
        problem.setDetail(messages.problemDetail(slug, locale));
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        return problem;
    }

    /** {@link #respond} con el tipo de retorno de los métodos heredados de {@link ResponseEntityExceptionHandler}. */
    private static ResponseEntity<Object> respondAny(ProblemDetail problem, HttpHeaders headers) {
        ResponseEntity<ProblemDetail> response = respond(problem, headers);
        return new ResponseEntity<>(response.getBody(), response.getHeaders(), response.getStatusCode());
    }

    /** Respuesta de error con {@code Content-Type: application/problem+json} fijo, sin negociación de contenido. */
    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem, HttpHeaders headers) {
        return ResponseEntity.status(problem.getStatus())
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static String kebab(String name) {
        return name.toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
