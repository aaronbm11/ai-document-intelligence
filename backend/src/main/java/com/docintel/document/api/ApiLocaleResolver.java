package com.docintel.document.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.LocaleResolver;

/**
 * Idioma de la respuesta de la API a partir de {@code Accept-Language}: {@code es} (por defecto) o {@code en}, sin
 * región. Interpreta la cabecera con pesos ({@link Locale.LanguageRange#parse(String)}) y elige con
 * {@link Locale#lookup(List, java.util.Collection)}, que recorta la región ({@code en-US} → {@code en}), no distingue
 * mayúsculas, ignora {@code *} y descarta los rangos con {@code q=0}. Al excluir una variante regional con
 * {@code q=0}, {@code Locale.lookup} descarta también su idioma base aunque se pida aparte: {@code en-US;q=0, en} da
 * {@code es}. Es un comportamiento aceptado (cae en el idioma por defecto, nunca en uno no admitido) y no se corrige.
 * Si la cabecera falta, está en blanco, está mal
 * formada o no pide ningún idioma admitido, el idioma es {@code es}. Nunca usa el idioma del sistema ni el que
 * interpreta el contenedor ({@code request.getLocale()}), así que el resultado es el mismo en MockMvc, en Tomcat y en
 * cualquier máquina.
 */
public final class ApiLocaleResolver implements LocaleResolver {

    /** Idioma por defecto de la API. */
    public static final Locale SPANISH = Locale.of("es");
    /** Único idioma admitido además del español. */
    public static final Locale ENGLISH = Locale.of("en");

    private static final List<Locale> SUPPORTED = List.of(SPANISH, ENGLISH);

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        return resolve(request.getHeader(HttpHeaders.ACCEPT_LANGUAGE));
    }

    /** Idioma de un valor de {@code Accept-Language} (puede ser nulo). */
    static Locale resolve(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) {
            return SPANISH;
        }
        List<Locale.LanguageRange> ranges;
        try {
            ranges = Locale.LanguageRange.parse(acceptLanguage);
        } catch (IllegalArgumentException e) {
            return SPANISH;
        }
        Locale match = Locale.lookup(ranges, SUPPORTED);
        return ENGLISH.equals(match) ? ENGLISH : SPANISH;
    }

    /** El idioma solo depende de la cabecera de cada petición: no se puede fijar. */
    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        throw new UnsupportedOperationException("el idioma de la API solo depende de Accept-Language");
    }
}
