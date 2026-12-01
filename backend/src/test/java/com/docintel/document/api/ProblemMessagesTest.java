package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** Claves de los textos de los Problem Details en {@code messages.properties}. */
class ProblemMessagesTest {

    // Spec: document-api / Requirement: Errores como Problem Details
    @Test
    void cadaClaveDeLaTablaExisteYNoEstaEnBlanco() throws IOException {
        Properties messages = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("messages.properties")) {
            assertThat(in).isNotNull();
            messages.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }

        assertThat(ProblemTexts.BY_SLUG).hasSize(19);
        ProblemTexts.BY_SLUG.forEach((slug, texts) -> {
            assertThat(messages.getProperty("problem." + slug + ".title")).as(slug + ".title").isNotBlank()
                    .isEqualTo(texts.title());
            assertThat(messages.getProperty("problem." + slug + ".detail")).as(slug + ".detail").isNotBlank()
                    .isEqualTo(texts.detail());
        });
    }
}
