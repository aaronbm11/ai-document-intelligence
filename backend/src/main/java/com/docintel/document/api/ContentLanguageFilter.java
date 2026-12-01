package com.docintel.document.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Cabeceras de idioma de todas las respuestas: {@code Content-Language} con el idioma que resuelve
 * {@link ApiLocaleResolver} ({@code es} o {@code en}, sin región) y {@code Vary: Accept-Language}, porque el cuerpo
 * cambia según esa cabecera. Se fijan antes de pasar la petición a la cadena, así que cubren el controlador, el advice
 * y los errores de Spring MVC. {@code Vary} se añade sin borrar otros valores.
 */
@Component
public class ContentLanguageFilter extends OncePerRequestFilter {

    private final ApiLocaleResolver localeResolver;

    public ContentLanguageFilter(ApiLocaleResolver localeResolver) {
        this.localeResolver = Objects.requireNonNull(localeResolver, "localeResolver");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader(HttpHeaders.CONTENT_LANGUAGE, localeResolver.resolveLocale(request).getLanguage());
        response.addHeader(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE);
        chain.doFilter(request, response);
    }
}
