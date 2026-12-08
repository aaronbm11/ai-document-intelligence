package com.docintel.document.api;

import com.docintel.processing.ProcessingWarning;
import com.docintel.review.ReviewErrorCode;
import com.docintel.validation.Finding;
import java.util.Locale;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;

/**
 * Textos de la API en el idioma de la respuesta, resueltos con el {@link MessageSource} de la aplicación
 * ({@code messages.properties} en español y {@code messages_en.properties} en inglés). No es un bean: el advice y el
 * controlador la crean en su constructor a partir del {@code MessageSource} autoconfigurado.
 */
final class ApiMessages {

    private static final Logger LOG = LoggerFactory.getLogger(ApiMessages.class);
    private static final String INTERNAL_ERROR_SLUG = "internal-error";

    private final MessageSource messageSource;

    ApiMessages(MessageSource messageSource) {
        this.messageSource = Objects.requireNonNull(messageSource, "messageSource");
    }

    /** {@code problem.<slug>.title}, sin argumentos: no pasa por {@code MessageFormat} y conserva las comillas simples. */
    String problemTitle(String slug, Locale locale) {
        return problem(slug, "title", locale);
    }

    /** {@code problem.<slug>.detail}, sin argumentos: no pasa por {@code MessageFormat} y conserva las comillas simples. */
    String problemDetail(String slug, Locale locale) {
        return problem(slug, "detail", locale);
    }

    /**
     * Texto {@code problem.<slug>.<part>}. Si falta la clave, usa el de {@code problem.internal-error.<part>} del mismo
     * idioma y registra un WARN en español con la clave que falta, para que el error no acabe en la respuesta
     * {@code /error} por defecto de Spring.
     */
    private String problem(String slug, String part, Locale locale) {
        String key = "problem." + slug + "." + part;
        try {
            return messageSource.getMessage(key, null, locale);
        } catch (NoSuchMessageException e) {
            if (INTERNAL_ERROR_SLUG.equals(slug)) {
                throw e;
            }
            LOG.warn("Falta el texto de la API: clave={}, idioma={}; se usa el del error interno", key,
                    locale.getLanguage());
            return messageSource.getMessage("problem." + INTERNAL_ERROR_SLUG + "." + part, null, locale);
        }
    }

    /**
     * Mensaje de un hallazgo: {@code finding.<CODE>} con sus argumentos, que se insertan tal cual (son cadenas, así que
     * {@code MessageFormat} no les aplica formato numérico ni de fecha y no interpreta sus comillas ni sus llaves).
     */
    String finding(Finding finding, Locale locale) {
        return messageSource.getMessage("finding." + finding.code().name(), finding.args().toArray(), locale);
    }

    /**
     * Mensaje de un aviso del procesado: {@code warning.<CODE>} con sus argumentos, insertados tal cual. Nunca usa
     * {@link ProcessingWarning#message()}, que puede llevar el detalle técnico del OCR o de una excepción.
     */
    String warning(ProcessingWarning warning, Locale locale) {
        return messageSource.getMessage("warning." + warning.code().name(), warning.args().toArray(), locale);
    }

    /** Mensaje de un error de revisión: {@code review-error.<CODE>}, sin argumentos. */
    String reviewError(ReviewErrorCode code, Locale locale) {
        return messageSource.getMessage("review-error." + code.name(), null, locale);
    }
}
