package com.docintel.processing.ocr;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;

/** Salta el test (con un aviso claro) si Tesseract con el idioma {@code spa} no está disponible. */
final class TesseractAvailability {

    private TesseractAvailability() {}

    static void check(String tesseractPath) {
        Assumptions.assumeTrue(hasSpanish(tesseractPath), "Tesseract con idioma spa no disponible en "
                + tesseractPath + ": instala tesseract-ocr y tesseract-ocr-spa");
    }

    private static boolean hasSpanish(String tesseractPath) {
        try {
            Process process = new ProcessBuilder(tesseractPath, "--list-langs").redirectErrorStream(true).start();
            process.getOutputStream().close();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0 && output.lines().anyMatch(line -> line.strip().equals("spa"));
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
