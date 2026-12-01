package com.docintel.document;

/**
 * Configuración del pipeline, sin ninguna dependencia de Spring: los límites del extracto que se envía a clasificar.
 * Los valores se validan al construir; un valor no válido produce {@link IllegalArgumentException}.
 *
 * @param excerptMaxPages páginas con texto que se clasifican, entre {@link #MIN_PAGES} y {@link #MAX_PAGES}
 * @param excerptMaxCharsPerPage caracteres (unidades UTF-16) por página, entre {@link #MIN_CHARS} y
 *     {@link #MAX_CHARS}
 */
public record DocumentPipelineProperties(int excerptMaxPages, int excerptMaxCharsPerPage) {

    public static final int DEFAULT_MAX_PAGES = 2;
    public static final int DEFAULT_MAX_CHARS_PER_PAGE = 4_000;
    public static final int MIN_PAGES = 1;
    public static final int MAX_PAGES = 50;
    public static final int MIN_CHARS = 500;
    public static final int MAX_CHARS = 100_000;

    public DocumentPipelineProperties {
        if (excerptMaxPages < MIN_PAGES || excerptMaxPages > MAX_PAGES) {
            throw new IllegalArgumentException("excerptMaxPages debe estar entre " + MIN_PAGES + " y " + MAX_PAGES
                    + ": " + excerptMaxPages);
        }
        if (excerptMaxCharsPerPage < MIN_CHARS || excerptMaxCharsPerPage > MAX_CHARS) {
            throw new IllegalArgumentException("excerptMaxCharsPerPage debe estar entre " + MIN_CHARS + " y "
                    + MAX_CHARS + ": " + excerptMaxCharsPerPage);
        }
    }

    /** Valores por defecto: 2 páginas y 4 000 caracteres por página. */
    public static DocumentPipelineProperties defaults() {
        return new DocumentPipelineProperties(DEFAULT_MAX_PAGES, DEFAULT_MAX_CHARS_PER_PAGE);
    }
}
