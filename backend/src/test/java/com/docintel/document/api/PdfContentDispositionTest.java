package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Cabecera {@code Content-Disposition} de la descarga del PDF. */
class PdfContentDispositionTest {

    private static void assertNames(Map<String, String> expected) {
        expected.forEach((name, encoded) -> {
            String header = PdfContentDisposition.header(name);

            assertThat(header).startsWith("inline;").endsWith("filename*=UTF-8''" + encoded)
                    .doesNotContain("\r", "\n");
        });
    }

    // Spec: document-api / Requirement: Nombre saneado del PDF / Scenario: Nombres peligrosos
    @Test
    void nombresPeligrosos() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put(null, "documento.pdf");
        names.put("..\\..\\factura \"nº 1\".PDF", "factura%20_n%C2%BA%201_.pdf");
        names.put("a\r\nSet-Cookie: x=1", "aSet-Cookie_%20x%3D1.pdf");
        names.put("albarán.pdf.exe", "albar%C3%A1n.pdf.exe.pdf");
        names.put("../", "documento.pdf");
        names.put("A".repeat(300), "A".repeat(100) + ".pdf");

        assertNames(names);
    }

    // Spec: document-api / Requirement: Nombre saneado del PDF
    @Test
    void cadaPasoDelSaneado() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("a/b\\c/factura.pdf", "factura.pdf");
        names.put("<a>:b|c?d*e;f%g", "_a__b_c_d_e_f_g.pdf");
        names.put("a\u202Efdp.exe", "afdp.exe.pdf");
        names.put("a\u0000\u2028\u2029\uD800b", "ab.pdf");
        names.put(" .. factura .. .pdf", "factura.pdf");
        names.put(".pdf", "documento.pdf");
        names.put("", "documento.pdf");
        names.put("😀".repeat(101), "%F0%9F%98%80".repeat(100) + ".pdf");

        assertNames(names);
    }
}
