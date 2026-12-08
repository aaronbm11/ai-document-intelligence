package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.processing.WarningCode;
import com.docintel.review.ReviewErrorCode;
import com.docintel.validation.FindingCode;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;

/** Tablas de mensajes de la API: {@code messages.properties} (es, por defecto) y {@code messages_en.properties} (en). */
class ProblemMessagesTest {

    static final Properties ES = AppMessageSource.load("messages.properties");
    static final Properties EN = AppMessageSource.load("messages_en.properties");

    // Spec: document-api / Requirement: Errores como Problem Details
    // Spec: document-api / Requirement: Tablas de mensajes es y en
    @Test
    void cadaClaveDeLaTablaExisteYNoEstaEnBlanco() {
        assertThat(ProblemTexts.BY_SLUG).hasSize(30);
        assertThat(ProblemTexts.EN.keySet()).containsExactlyElementsOf(ProblemTexts.BY_SLUG.keySet());
        assertThat(ES.stringPropertyNames()).isEqualTo(EN.stringPropertyNames());
        assertTexts(ES, ProblemTexts.BY_SLUG);
        assertTexts(EN, ProblemTexts.EN);
        for (Properties table : new Properties[] {ES, EN}) {
            table.stringPropertyNames().forEach(key -> assertThat(table.getProperty(key)).as(key).isNotBlank());
        }
    }

    private static void assertTexts(Properties table, Map<String, ProblemTexts.Texts> texts) {
        texts.forEach((slug, expected) -> {
            assertThat(table.getProperty("problem." + slug + ".title")).as(slug + ".title").isNotBlank()
                    .isEqualTo(expected.title());
            assertThat(table.getProperty("problem." + slug + ".detail")).as(slug + ".detail").isNotBlank()
                    .isEqualTo(expected.detail());
        });
    }

    // Spec: document-api / Requirement: Tablas de mensajes es y en / Scenario: Configuración del MessageSource
    @Test
    void configuracionDelMessageSource() {
        AppMessageSource.run(context -> {
            assertThat(context.getEnvironment().getProperty("spring.messages.encoding")).isEqualTo("UTF-8");
            assertThat(context.getEnvironment().getProperty("spring.messages.fallback-to-system-locale"))
                    .isEqualTo("false");
            assertThat(context.getEnvironment().getProperty("spring.messages.always-use-message-format"))
                    .isEqualTo("false");
            assertThat(context.getBean(MessageSource.class)
                    .getMessage("problem.invalid-request.detail", null, Locale.of("en")))
                    .isEqualTo("The request must be multipart/form-data with the PDF file in the 'file' part.");
        });
    }

    // Spec: document-api / Requirement: Tablas de mensajes es y en / Scenario: El español no depende del idioma del sistema
    @Test
    void elEspanolNoDependeDelIdiomaDelSistema() {
        AppMessageSource.withEnglishJvm(() -> AppMessageSource.run(context ->
                assertThat(context.getBean(MessageSource.class)
                        .getMessage("problem.file-unreadable.title", null, Locale.of("es")))
                        .isEqualTo("PDF ilegible")
                        .isNotEqualTo("Unreadable PDF")));
    }

    // Spec: document-api / Requirement: Tablas de mensajes es y en / Scenario: Caracteres no ASCII
    @Test
    void caracteresNoAscii() {
        AppMessageSource.run(context -> {
            MessageSource messages = context.getBean(MessageSource.class);

            assertThat(messages.getMessage("problem.file-unreadable.detail", null, Locale.of("es")))
                    .isEqualTo("El PDF está dañado o no se puede leer.");
            assertThat(messages.getMessage("finding.CUOTA_IVA_INCOHERENTE", new Object[] {"6.00", "5.0000"},
                    Locale.of("en")))
                    .isEqualTo("The VAT amount (6.00) does not match base × rate / 100 (5.0000).");
        });
    }

    /** Claves de cada tabla: 2 por cada {@code type}, una por cada código de hallazgo, de aviso y de revisión. */
    private static Set<String> expectedKeys() {
        Set<String> keys = new TreeSet<>();
        ProblemTexts.BY_SLUG.keySet().forEach(slug -> {
            keys.add("problem." + slug + ".title");
            keys.add("problem." + slug + ".detail");
        });
        Arrays.stream(FindingCode.values()).forEach(code -> keys.add("finding." + code.name()));
        Arrays.stream(WarningCode.values()).forEach(code -> keys.add("warning." + code.name()));
        Arrays.stream(ReviewErrorCode.values()).forEach(code -> keys.add("review-error." + code.name()));
        return keys;
    }

    // Spec: document-api / Requirement: Tablas de mensajes es y en / Scenario: Mismas claves y ningún texto en blanco
    @Test
    void mismasClavesYNingunTextoEnBlanco() {
        int expectedSize = 2 * 30 + FindingCode.values().length + WarningCode.values().length
                + ReviewErrorCode.values().length;

        assertThat(ES.stringPropertyNames()).isEqualTo(EN.stringPropertyNames()).hasSize(expectedSize);
        assertThat(expectedSize).isEqualTo(83);
        for (Properties table : new Properties[] {ES, EN}) {
            table.stringPropertyNames().forEach(key -> assertThat(table.getProperty(key)).as(key).isNotBlank());
        }
    }

    // Spec: document-api / Requirement: Tablas de mensajes es y en / Scenario: Una clave por cada type y por cada código
    @Test
    void unaClavePorCadaTypeYPorCadaCodigo() {
        assertThat(ProblemTexts.BY_SLUG).hasSize(30);
        assertThat(FindingCode.values()).hasSize(11);
        assertThat(WarningCode.values()).hasSize(6);
        assertThat(ReviewErrorCode.values()).hasSize(6);
        assertThat(ProblemTexts.REVIEW_ERRORS).hasSize(6);
        ProblemTexts.REVIEW_ERRORS.forEach((code, texts) -> {
            assertThat(ES.getProperty("review-error." + code)).as(code).isEqualTo(texts.es());
            assertThat(EN.getProperty("review-error." + code)).as(code).isEqualTo(texts.en());
        });
        assertThat(new TreeSet<>(ES.stringPropertyNames())).isEqualTo(expectedKeys());
        assertThat(new TreeSet<>(EN.stringPropertyNames())).isEqualTo(expectedKeys());
        assertTexts(ES, ProblemTexts.BY_SLUG);
        assertTexts(EN, ProblemTexts.EN);
    }

    // Spec: document-api / Requirement: Tablas de mensajes es y en / Scenario: Plantillas que conservan sus argumentos
    @Test
    void plantillasQueConservanSusArgumentos() {
        Map<Locale, Properties> tables = Map.of(Locale.of("es"), ES, Locale.of("en"), EN);
        tables.forEach((locale, table) -> {
            for (FindingCode code : FindingCode.values()) {
                assertTemplate(table.getProperty("finding." + code.name()), code.argumentCount(), locale, code.name());
            }
            for (WarningCode code : WarningCode.values()) {
                assertTemplate(table.getProperty("warning." + code.name()), code.argumentCount(), locale, code.name());
            }
            for (ReviewErrorCode code : ReviewErrorCode.values()) {
                assertTemplate(table.getProperty("review-error." + code.name()), 0, locale, code.name());
            }
        });
    }

    private static void assertTemplate(String template, int argumentCount, Locale locale, String code) {
        String label = locale + " " + code;
        assertThat(template).as(label).isNotNull().doesNotContain("'");
        Object[] samples = new Object[argumentCount];
        for (int i = 0; i < argumentCount; i++) {
            samples[i] = "«arg" + i + "»";
        }

        String formatted = new MessageFormat(template, locale).format(samples);

        for (Object sample : samples) {
            assertThat(formatted).as(label).contains((String) sample);
        }
        assertThat(formatted).as(label).doesNotContain("{");
    }
}
