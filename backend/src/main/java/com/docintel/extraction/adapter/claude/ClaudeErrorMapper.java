package com.docintel.extraction.adapter.claude;

import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.ErrorType;
import com.docintel.extraction.ExtractionFailureReason;
import java.io.InterruptedIOException;

/**
 * Traduce el error final de una llamada a la API (tras los reintentos del SDK) a un motivo de fallo y a un mensaje sin
 * datos del documento ni la clave. Se decide de lo más específico a lo más general: código HTTP de
 * {@link AnthropicServiceException}, cuerpo ilegible ({@link AnthropicInvalidDataException}), tiempo agotado
 * ({@link InterruptedIOException} en la cadena de causas, incluido {@code SocketTimeoutException}) y cualquier otro
 * error (conexión rechazada o cortada, DNS...).
 */
final class ClaudeErrorMapper {

    /**
     * Resultado de la traducción.
     *
     * @param reason motivo del fallo
     * @param message mensaje de la {@code ExtractionFailedException}
     * @param sdkType nombre de clase de la excepción original (solo para el log)
     * @param sdkMessage mensaje de la excepción original recortado (solo para el log)
     */
    record Failure(ExtractionFailureReason reason, String message, String sdkType, String sdkMessage) {}

    private ClaudeErrorMapper() {}

    /** Fallo de una respuesta cuyos campos el SDK no pudo interpretar al leerlos (cuerpo ilegible). */
    static Failure unreadableBody(RuntimeException original, String apiKey) {
        return failure(ExtractionFailureReason.INVALID_RESPONSE,
                "La respuesta de la API de Anthropic no se pudo interpretar", original, apiKey);
    }

    /**
     * Motivo según el código HTTP: 401/403 → {@code AUTHENTICATION_FAILED}, 429 → {@code RATE_LIMITED}, otros 4xx →
     * {@code REQUEST_REJECTED} y 5xx (o cualquier otro código) → {@code PROVIDER_UNAVAILABLE}.
     */
    static ExtractionFailureReason reasonForStatus(int status) {
        if (status == 401 || status == 403) {
            return ExtractionFailureReason.AUTHENTICATION_FAILED;
        }
        if (status == 429) {
            return ExtractionFailureReason.RATE_LIMITED;
        }
        if (status >= 400 && status < 500) {
            return ExtractionFailureReason.REQUEST_REJECTED;
        }
        return ExtractionFailureReason.PROVIDER_UNAVAILABLE;
    }

    /**
     * Traduce una excepción lanzada por el SDK durante la llamada. Cualquier aparición de la clave en los mensajes
     * externos se sustituye por {@code ***}.
     */
    static Failure map(RuntimeException exception, String apiKey) {
        if (exception instanceof AnthropicServiceException service) {
            int status = service.statusCode();
            String errorType = service.errorType().map(ErrorType::asString).orElse("desconocido");
            StringBuilder message = new StringBuilder("La API de Anthropic respondió HTTP ")
                    .append(status).append(" (").append(ClaudeDocumentExtractor.truncate(errorType)).append(')');
            service.apiMessage().filter(text -> !text.isBlank())
                    .ifPresent(text -> message.append(": ").append(ClaudeDocumentExtractor.truncate(text)));
            return failure(reasonForStatus(status), message.toString(), exception, apiKey);
        }
        if (exception instanceof AnthropicInvalidDataException) {
            return unreadableBody(exception, apiKey);
        }
        if (hasCause(exception, InterruptedIOException.class)) {
            return failure(ExtractionFailureReason.TIMEOUT,
                    "Tiempo agotado esperando a la API de Anthropic", exception, apiKey);
        }
        return failure(ExtractionFailureReason.PROVIDER_UNAVAILABLE,
                "No se pudo completar la llamada a la API de Anthropic", exception, apiKey);
    }

    private static Failure failure(ExtractionFailureReason reason, String message, RuntimeException original,
            String apiKey) {
        return new Failure(reason, mask(message, apiKey), original.getClass().getName(),
                ClaudeDocumentExtractor.truncate(mask(original.getMessage(), apiKey)));
    }

    /** Sustituye por {@code ***} cada aparición de la clave (si la hay) en un texto externo. */
    static String mask(String text, String apiKey) {
        if (text == null || apiKey == null || apiKey.isBlank()) {
            return text;
        }
        return text.replace(apiKey, "***");
    }

    private static boolean hasCause(Throwable exception, Class<? extends Throwable> type) {
        int depth = 0;
        for (Throwable current = exception; current != null && depth < 20; current = current.getCause(), depth++) {
            if (type.isInstance(current)) {
                return true;
            }
        }
        return false;
    }
}
