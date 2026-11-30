package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class FakeOcrEngineTest {

    private static final BufferedImage IMAGE = new BufferedImage(20, 30, BufferedImage.TYPE_BYTE_GRAY);

    @Test
    void respondePorPaginaYRegistraLasPeticiones() {
        FakeOcrEngine ocr = new FakeOcrEngine()
                .text(1, "TOTAL")
                .result(2, OcrResult.timeout("lento"))
                .failWith(3, new IllegalStateException("boom"));

        assertThat(ocr.recognize(new OcrRequest(1, IMAGE, 300))).isEqualTo(OcrResult.success("TOTAL"));
        assertThat(ocr.recognize(new OcrRequest(2, IMAGE, 227)).status()).isEqualTo(OcrStatus.TIMEOUT);
        assertThatThrownBy(() -> ocr.recognize(new OcrRequest(3, IMAGE, 300)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(ocr.recognize(new OcrRequest(4, IMAGE, 300)).status()).isEqualTo(OcrStatus.UNAVAILABLE);

        assertThat(ocr.requestedPages()).containsExactly(1, 2, 3, 4);
        assertThat(ocr.requests().get(1)).isEqualTo(new FakeOcrEngine.ReceivedRequest(2, 20, 30, 227));
    }

    @Test
    void respuestaPorDefectoConfigurable() {
        FakeOcrEngine ocr = new FakeOcrEngine().byDefault(OcrResult.failed("x"));

        assertThat(ocr.recognize(new OcrRequest(7, IMAGE, 300)).status()).isEqualTo(OcrStatus.FAILED);
    }
}
