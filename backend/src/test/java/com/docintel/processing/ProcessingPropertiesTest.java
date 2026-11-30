package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Validación de {@link ProcessingProperties} sin Spring. */
class ProcessingPropertiesTest {

    private static final ProcessingProperties D = ProcessingProperties.defaults();

    @Test
    void defaultsDevuelveLosValoresPorDefecto() {
        assertThat(D.maxFileSizeBytes()).isEqualTo(10_485_760L);
        assertThat(D.maxPages()).isEqualTo(50);
        assertThat(D.minNativeChars()).isEqualTo(10);
        assertThat(D.dpi()).isEqualTo(300);
        assertThat(D.maxImagePixels()).isEqualTo(40_000_000L);
        assertThat(D.language()).isEqualTo("spa");
        assertThat(D.tesseractPath()).isEqualTo("tesseract");
        assertThat(D.timeout()).isEqualTo(Duration.ofSeconds(60));
        assertThat(D.workDir()).isEqualTo(Path.of(System.getProperty("java.io.tmpdir")));
    }

    @Test
    void aceptaLosLimitesDeLosRangos() {
        new ProcessingProperties(104_857_600L, 1, 1, 150, 1, "spa+eng", "/usr/bin/tesseract",
                Duration.ofMillis(1), D.workDir());
        new ProcessingProperties(1, 1, 1, 600, 1, "spa", "tesseract", Duration.ofSeconds(1), D.workDir());
    }

    static Stream<Arguments> invalidValues() {
        return Stream.of(
                invalid("max-file-size 0 bytes", p -> with(0, p.maxPages(), p.minNativeChars(), p.dpi(),
                        p.maxImagePixels(), p.language(), p.tesseractPath(), p.timeout(), p.workDir())),
                invalid("max-file-size 104 857 601 bytes", p -> with(104_857_601L, p.maxPages(),
                        p.minNativeChars(), p.dpi(), p.maxImagePixels(), p.language(), p.tesseractPath(),
                        p.timeout(), p.workDir())),
                invalid("max-pages 0", p -> with(p.maxFileSizeBytes(), 0, p.minNativeChars(), p.dpi(),
                        p.maxImagePixels(), p.language(), p.tesseractPath(), p.timeout(), p.workDir())),
                invalid("min-native-chars 0", p -> with(p.maxFileSizeBytes(), p.maxPages(), 0, p.dpi(),
                        p.maxImagePixels(), p.language(), p.tesseractPath(), p.timeout(), p.workDir())),
                invalid("ocr.dpi 149", p -> with(p.maxFileSizeBytes(), p.maxPages(), p.minNativeChars(), 149,
                        p.maxImagePixels(), p.language(), p.tesseractPath(), p.timeout(), p.workDir())),
                invalid("ocr.dpi 601", p -> with(p.maxFileSizeBytes(), p.maxPages(), p.minNativeChars(), 601,
                        p.maxImagePixels(), p.language(), p.tesseractPath(), p.timeout(), p.workDir())),
                invalid("ocr.max-image-pixels 0", p -> with(p.maxFileSizeBytes(), p.maxPages(),
                        p.minNativeChars(), p.dpi(), 0, p.language(), p.tesseractPath(), p.timeout(), p.workDir())),
                invalid("ocr.max-image-pixels -1", p -> with(p.maxFileSizeBytes(), p.maxPages(),
                        p.minNativeChars(), p.dpi(), -1, p.language(), p.tesseractPath(), p.timeout(),
                        p.workDir())),
                invalid("ocr.timeout 0s", p -> with(p.maxFileSizeBytes(), p.maxPages(), p.minNativeChars(),
                        p.dpi(), p.maxImagePixels(), p.language(), p.tesseractPath(), Duration.ZERO, p.workDir())),
                invalid("ocr.language spa; rm -rf /", p -> with(p.maxFileSizeBytes(), p.maxPages(),
                        p.minNativeChars(), p.dpi(), p.maxImagePixels(), "spa; rm -rf /", p.tesseractPath(),
                        p.timeout(), p.workDir())),
                invalid("ocr.language vacío", p -> with(p.maxFileSizeBytes(), p.maxPages(), p.minNativeChars(),
                        p.dpi(), p.maxImagePixels(), "", p.tesseractPath(), p.timeout(), p.workDir())),
                invalid("ocr.tesseract-path en blanco", p -> with(p.maxFileSizeBytes(), p.maxPages(),
                        p.minNativeChars(), p.dpi(), p.maxImagePixels(), p.language(), "   ", p.timeout(),
                        p.workDir())),
                invalid("ocr.work-dir inexistente", p -> with(p.maxFileSizeBytes(), p.maxPages(),
                        p.minNativeChars(), p.dpi(), p.maxImagePixels(), p.language(), p.tesseractPath(),
                        p.timeout(), Path.of("/ruta/inexistente"))));
    }

    // Spec: pdf-text-extraction / Requirement: Configuración del procesamiento / Scenario: Valores no válidos
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidValues")
    void valorNoValidoFallaAlConstruir(String description, UnaryOperator<ProcessingProperties> change) {
        assertThatThrownBy(() -> change.apply(D)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Arguments invalid(String description, UnaryOperator<ProcessingProperties> change) {
        return Arguments.of(description, change);
    }

    private static ProcessingProperties with(long maxFileSizeBytes, int maxPages,
            int minNativeChars, int dpi, long maxImagePixels, String language, String tesseractPath,
            Duration timeout, Path workDir) {
        return new ProcessingProperties(maxFileSizeBytes, maxPages, minNativeChars, dpi, maxImagePixels, language,
                tesseractPath, timeout, workDir);
    }
}
