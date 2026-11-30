package com.docintel.processing;

/** Variantes de {@link ProcessingProperties#defaults()} con un único valor cambiado. */
final class TestProperties {

    private static final ProcessingProperties D = ProcessingProperties.defaults();

    private TestProperties() {}

    static ProcessingProperties maxFileSize(long bytes) {
        return new ProcessingProperties(bytes, D.maxPages(), D.minNativeChars(), D.dpi(), D.maxImagePixels(),
                D.language(), D.tesseractPath(), D.timeout(), D.workDir());
    }

    static ProcessingProperties minNativeChars(int chars) {
        return new ProcessingProperties(D.maxFileSizeBytes(), D.maxPages(), chars, D.dpi(), D.maxImagePixels(),
                D.language(), D.tesseractPath(), D.timeout(), D.workDir());
    }

    static ProcessingProperties maxImagePixels(long pixels) {
        return new ProcessingProperties(D.maxFileSizeBytes(), D.maxPages(), D.minNativeChars(), D.dpi(), pixels,
                D.language(), D.tesseractPath(), D.timeout(), D.workDir());
    }
}
