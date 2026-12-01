package com.docintel.extraction.adapter.claude.config;

import com.docintel.extraction.adapter.claude.ClaudeClassificationProperties;
import com.docintel.extraction.adapter.claude.ClaudeProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Enlace de las propiedades {@code docintel.extraction.claude.classification.*}. La validación vive en
 * {@link ClaudeClassificationProperties}, a la que se convierte con {@link #toProperties()}. La clave, la URL base, el
 * tiempo máximo, los reintentos y los precios son los de {@code docintel.extraction.claude.*}.
 *
 * @param effort {@code low}, {@code medium} o {@code high}
 */
@ConfigurationProperties("docintel.extraction.claude.classification")
public record ClaudeClassificationConfigurationProperties(
        @DefaultValue(ClaudeClassificationProperties.DEFAULT_MODEL) String model,
        @DefaultValue("2048") int maxTokens,
        @DefaultValue("low") String effort,
        @DefaultValue(ClaudeProperties.DEFAULT_PROMPT_VERSION) String promptVersion) {

    /**
     * Convierte a {@link ClaudeClassificationProperties}.
     *
     * @throws IllegalArgumentException si algún valor no es válido
     */
    public ClaudeClassificationProperties toProperties() {
        return new ClaudeClassificationProperties(model, maxTokens, ClaudeProperties.Effort.of(effort), promptVersion);
    }
}
