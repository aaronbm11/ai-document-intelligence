package com.docintel.processing.config;

import com.docintel.processing.ProcessingProperties;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Enlace de las propiedades {@code docintel.processing.*}. La validación vive en {@link ProcessingProperties}, a la que
 * se convierte con {@link #toProperties()}.
 */
@ConfigurationProperties("docintel.processing")
public record ProcessingConfigurationProperties(
        @DefaultValue("10MB") DataSize maxFileSize,
        @DefaultValue("50") int maxPages,
        @DefaultValue("10") int minNativeChars,
        @DefaultValue Ocr ocr) {

    /** Propiedades {@code docintel.processing.ocr.*}; {@code workDir} no tiene defecto (depende del sistema). */
    public record Ocr(
            @DefaultValue("300") int dpi,
            @DefaultValue("40000000") long maxImagePixels,
            @DefaultValue("spa") String language,
            @DefaultValue("tesseract") String tesseractPath,
            @DefaultValue("60s") Duration timeout,
            Path workDir) {}

    /** Convierte a {@link ProcessingProperties}; un {@code workDir} nulo se sustituye por {@code java.io.tmpdir}. */
    public ProcessingProperties toProperties() {
        Path workDir = ocr.workDir() != null ? ocr.workDir() : Path.of(System.getProperty("java.io.tmpdir"));
        return new ProcessingProperties(
                maxFileSize.toBytes(),
                maxPages,
                minNativeChars,
                ocr.dpi(),
                ocr.maxImagePixels(),
                ocr.language(),
                ocr.tesseractPath(),
                ocr.timeout(),
                workDir);
    }
}
