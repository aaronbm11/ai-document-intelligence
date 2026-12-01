package com.docintel.document.api;

import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.processing.RejectionCode;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Convierte los errores de la API en Problem Details (RFC 9457, {@code application/problem+json}) con un {@code type}
 * estable {@code urn:docintel:problem:<slug>}, {@code instance} igual a la ruta y {@code title} y {@code detail} fijos
 * en español, resueltos con el {@link MessageSource} (claves {@code problem.<slug>.title} y
 * {@code problem.<slug>.detail} de {@code messages.properties}) en un {@code Locale} español fijo. Nunca copia el
 * mensaje de una excepción, el del procesado ni el del proveedor del LLM.
 *
 * <ul>
 *   <li>Falta la parte {@code file} o multipart mal formado: 400 {@code invalid-request}.
 *   <li>Petición que no es {@code multipart/form-data}: 415 {@code unsupported-media-type}.
 *   <li>Fichero por encima del límite o rechazo {@code TOO_LARGE}: 413 {@code file-too-large} con {@code code}.
 *   <li>Otros rechazos del PDF: 422 {@code file-<código>} con {@code code}.
 *   <li>Fallos del LLM: 502, 503 o 504 {@code llm-<motivo>} con {@code stage}, {@code reason} y {@code retryable}, y
 *       {@code Retry-After: 30} si es reintentable.
 *   <li>Cualquier otra excepción: 500 {@code internal-error}; el log solo registra el nombre de su clase.
 * </ul>
 */
@RestControllerAdvice
public class DocumentApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** Prefijo de los {@code type}. */
    static final String TYPE_PREFIX = "urn:docintel:problem:";
    /** Segundos de la cabecera {@code Retry-After} en los fallos reintentables. */
    static final String RETRY_AFTER_SECONDS = "30";
    /** Idioma fijo de los textos: la API no atiende {@code Accept-Language} en este cambio. */
    static final Locale LOCALE = Locale.of("es");

    private static final Logger LOG = LoggerFactory.getLogger(DocumentApiExceptionHandler.class);

    private final MessageSource messages;

    public DocumentApiExceptionHandler(MessageSource messages) {
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestPart(MissingServletRequestPartException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(ex, problem(HttpStatus.BAD_REQUEST, "invalid-request", request), headers,
                HttpStatus.BAD_REQUEST, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(ex,
                problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type", request), headers,
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, request);
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(ex, tooLarge(request), headers, HttpStatus.CONTENT_TOO_LARGE, request);
    }

    /** Multipart mal formado (con Tomcat real llega como {@link MultipartException} genérica). */
    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ProblemDetail> handleMultipart(MultipartException ex, WebRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "invalid-request", request), new HttpHeaders());
    }

    @ExceptionHandler(DocumentRejectedException.class)
    ResponseEntity<ProblemDetail> handleRejected(DocumentRejectedException ex, WebRequest request) {
        if (ex.code() == RejectionCode.TOO_LARGE) {
            return respond(tooLarge(request), new HttpHeaders());
        }
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, "file-" + kebab(ex.code().name()), request);
        problem.setProperty("code", ex.code().name());
        return respond(problem, new HttpHeaders());
    }

    @ExceptionHandler(LlmFailureException.class)
    ResponseEntity<ProblemDetail> handleLlmFailure(LlmFailureException ex, WebRequest request) {
        ExtractionFailureReason reason = ex.reason();
        ProblemDetail problem = problem(statusOf(reason), "llm-" + kebab(reason.name()), request);
        problem.setProperty("stage", ex.stage().name());
        problem.setProperty("reason", reason.name());
        problem.setProperty("retryable", reason.retryable());
        HttpHeaders headers = new HttpHeaders();
        if (reason.retryable()) {
            headers.set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        }
        return respond(problem, headers);
    }

    /** Error no previsto: 500 genérico, sin detalles internos; el log solo lleva el nombre de la clase. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, WebRequest request) {
        LOG.error("Error interno al procesar la petición: {}", ex.getClass().getName());
        return respond(problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", request), new HttpHeaders());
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

    private ProblemDetail tooLarge(WebRequest request) {
        ProblemDetail problem = problem(HttpStatus.CONTENT_TOO_LARGE, "file-too-large", request);
        problem.setProperty("code", RejectionCode.TOO_LARGE.name());
        return problem;
    }

    private ProblemDetail problem(HttpStatus status, String slug, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setType(URI.create(TYPE_PREFIX + slug));
        problem.setTitle(message("problem." + slug + ".title"));
        problem.setDetail(message("problem." + slug + ".detail"));
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        return problem;
    }

    /** Texto sin argumentos: no pasa por {@code MessageFormat}, que alteraría las comillas simples. */
    private String message(String key) {
        return messages.getMessage(key, null, LOCALE);
    }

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
