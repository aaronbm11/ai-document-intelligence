package com.docintel.document.config;

import com.docintel.document.DocumentPipelineProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Enlace de las propiedades {@code docintel.document.*}. La validación vive en {@link DocumentPipelineProperties}, a la
 * que se convierte con {@link #toProperties()}.
 */
@ConfigurationProperties("docintel.document")
public record DocumentConfigurationProperties(@DefaultValue ClassificationExcerpt classificationExcerpt) {

    /** Propiedades {@code docintel.document.classification-excerpt.*}. */
    public record ClassificationExcerpt(
            @DefaultValue("2") int maxPages,
            @DefaultValue("4000") int maxCharsPerPage) {}

    /**
     * Convierte a {@link DocumentPipelineProperties}.
     *
     * @throws IllegalArgumentException si algún valor está fuera de sus límites
     */
    public DocumentPipelineProperties toProperties() {
        return new DocumentPipelineProperties(classificationExcerpt.maxPages(), classificationExcerpt.maxCharsPerPage());
    }
}
