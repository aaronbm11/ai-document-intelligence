package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Tabla de la decisión 5 del diseño de {@code add-api-i18n}, sin Spring. */
class ApiLocaleResolverTest {

    private final ApiLocaleResolver resolver = new ApiLocaleResolver();

    private Locale resolve(String acceptLanguage) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/documents");
        if (acceptLanguage != null) {
            request.addHeader("Accept-Language", acceptLanguage);
        }
        return resolver.resolveLocale(request);
    }

    private static void withEnglishJvm(Runnable check) {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.ENGLISH);
        try {
            check.run();
        } finally {
            Locale.setDefault(previous);
        }
    }

    // Spec: document-api / Requirement: Idioma de la respuesta / Scenario: Variantes de los idiomas admitidos
    @Test
    void variantesDeLosIdiomasAdmitidos() {
        withEnglishJvm(() -> {
            String[] headers = {"en", "EN", "en-US", "en-GB, es;q=0.9", "es", "es-ES", "es-419"};
            String[] expected = {"en", "en", "en", "en", "es", "es", "es"};
            for (int i = 0; i < headers.length; i++) {
                Locale locale = resolve(headers[i]);
                assertThat(locale).as(headers[i]).isEqualTo(Locale.of(expected[i]));
                assertThat(locale.getCountry()).as(headers[i]).isEmpty();
            }
        });
    }

    // Spec: document-api / Requirement: Idioma de la respuesta / Scenario: Lista con pesos
    @Test
    void listaConPesos() {
        withEnglishJvm(() -> {
            assertThat(resolve("fr;q=0.9, en;q=0.8")).isEqualTo(Locale.of("en"));
            assertThat(resolve("en;q=0.5, es;q=0.9")).isEqualTo(Locale.of("es"));
        });
    }

    // Spec: document-api / Requirement: Idioma de la respuesta / Scenario: Idioma no admitido o cabecera ausente
    @Test
    void idiomaNoAdmitidoOCabeceraAusente() {
        withEnglishJvm(() -> {
            assertThat(resolve(null)).isEqualTo(Locale.of("es"));
            // en-US;q=0 hace que Locale.lookup descarte también "en" (comportamiento aceptado, documentado).
            for (String header : new String[] {"", "fr", "de-DE", "*", "en;q=0", "en-US;q=0, en"}) {
                assertThat(resolve(header)).as("'" + header + "'").isEqualTo(Locale.of("es"));
            }
        });
    }

    // Spec: document-api / Requirement: Idioma de la respuesta / Scenario: Cabecera mal formada
    @Test
    void cabeceraMalFormada() {
        withEnglishJvm(() -> {
            for (String header : new String[] {"en;q=abc", "@@@", "en-"}) {
                assertThatCode(() -> resolve(header)).as(header).doesNotThrowAnyException();
                assertThat(resolve(header)).as(header).isEqualTo(Locale.of("es"));
            }
        });
    }

    @Test
    void elIdiomaNoSePuedeFijar() {
        assertThatThrownBy(() -> resolver.setLocale(new MockHttpServletRequest(), new MockHttpServletResponse(),
                Locale.ENGLISH)).isInstanceOf(UnsupportedOperationException.class);
    }
}
