package com.docintel.processing.ocr;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;

/** Sin la etiqueta ocr: se ejecuta en el build por defecto. */
class TesseractAvailabilityTest {

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Tesseract real ausente
    @Test
    void tesseractRealAusenteSaltaElTestConUnAvisoClaro() {
        assertThatThrownBy(() -> TesseractAvailability.check("/ruta/inexistente/tesseract"))
                .isInstanceOf(TestAbortedException.class)
                .hasMessageContaining("tesseract-ocr")
                .hasMessageContaining("tesseract-ocr-spa");
    }
}
