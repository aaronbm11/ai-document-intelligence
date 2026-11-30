package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;

import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class Jbig2DecoderTest {

    // Spec: pdf-text-extraction / Requirement: Decodificación de escaneos JBIG2 / Scenario: Lector JBIG2 registrado
    @Test
    void hayAlMenosUnLectorJbig2RegistradoEnImageIo() {
        ImageIO.scanForPlugins();

        assertThat(ImageIO.getImageReadersByFormatName("jbig2").hasNext()).isTrue();
    }
}
