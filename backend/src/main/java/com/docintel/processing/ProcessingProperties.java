package com.docintel.processing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Límites y parámetros del procesamiento de PDF, sin ninguna dependencia de Spring. Los valores se validan al
 * construir; un valor no válido produce {@link IllegalArgumentException}.
 *
 * @param maxFileSizeBytes tamaño máximo del fichero, mayor que 0 y como mucho {@link #MAX_FILE_SIZE_LIMIT_BYTES}
 * @param maxPages número máximo de páginas, ≥ 1
 * @param minNativeChars caracteres no blancos a partir de los cuales una página tiene texto útil, ≥ 1
 * @param dpi DPI de renderizado para el OCR, entre {@link #MIN_OCR_DPI} y {@link #MAX_OCR_DPI}
 * @param maxImagePixels píxeles máximos de la imagen renderizada, mayor que 0
 * @param language idioma (o idiomas unidos con {@code +}) de Tesseract
 * @param tesseractPath ruta o nombre del binario de Tesseract, no en blanco
 * @param timeout tiempo máximo del OCR de una página, mayor que 0
 * @param workDir directorio existente para los ficheros temporales del OCR
 */
public record ProcessingProperties(
        long maxFileSizeBytes,
        int maxPages,
        int minNativeChars,
        int dpi,
        long maxImagePixels,
        String language,
        String tesseractPath,
        Duration timeout,
        Path workDir) {

    /** Tope de {@code maxFileSizeBytes}: 100 MiB. El PDF se carga entero en memoria. */
    public static final long MAX_FILE_SIZE_LIMIT_BYTES = 100L * 1024 * 1024;
    /** DPI mínimo del renderizado para OCR; por debajo, la página no se renderiza. */
    public static final int MIN_OCR_DPI = 150;
    /** DPI máximo configurable. */
    public static final int MAX_OCR_DPI = 600;

    private static final Pattern LANGUAGE = Pattern.compile("^[A-Za-z0-9_]+(\\+[A-Za-z0-9_]+)*$");

    public ProcessingProperties {
        if (maxFileSizeBytes <= 0 || maxFileSizeBytes > MAX_FILE_SIZE_LIMIT_BYTES) {
            throw new IllegalArgumentException("maxFileSizeBytes debe ser mayor que 0 y como mucho "
                    + MAX_FILE_SIZE_LIMIT_BYTES + ": " + maxFileSizeBytes);
        }
        if (maxPages < 1) {
            throw new IllegalArgumentException("maxPages debe ser ≥ 1: " + maxPages);
        }
        if (minNativeChars < 1) {
            throw new IllegalArgumentException("minNativeChars debe ser ≥ 1: " + minNativeChars);
        }
        if (dpi < MIN_OCR_DPI || dpi > MAX_OCR_DPI) {
            throw new IllegalArgumentException(
                    "dpi debe estar entre " + MIN_OCR_DPI + " y " + MAX_OCR_DPI + ": " + dpi);
        }
        if (maxImagePixels <= 0) {
            throw new IllegalArgumentException("maxImagePixels debe ser mayor que 0: " + maxImagePixels);
        }
        if (language == null || !LANGUAGE.matcher(language).matches()) {
            throw new IllegalArgumentException("language no válido (p. ej. spa o spa+eng): " + language);
        }
        if (tesseractPath == null || tesseractPath.isBlank()) {
            throw new IllegalArgumentException("tesseractPath no puede ser nulo ni estar en blanco");
        }
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout debe ser mayor que 0: " + timeout);
        }
        if (workDir == null || !Files.isDirectory(workDir)) {
            throw new IllegalArgumentException("workDir debe ser un directorio existente: " + workDir);
        }
    }

    /** Valores por defecto: 10 MiB, 50 páginas, 10 caracteres, 300 DPI, 40 000 000 píxeles, spa, 60 s y tmpdir. */
    public static ProcessingProperties defaults() {
        return new ProcessingProperties(
                10L * 1024 * 1024,
                50,
                10,
                300,
                40_000_000L,
                "spa",
                "tesseract",
                Duration.ofSeconds(60),
                Path.of(System.getProperty("java.io.tmpdir")));
    }
}
