package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Texto nativo por página y entrada del procesamiento con PDF aceptados. */
class NativeTextExtractionTest {

    private final FakeOcrEngine ocr = new FakeOcrEngine();
    private final PdfTextExtractor extractor = new PdfTextExtractor(ProcessingProperties.defaults(), ocr);

    // Spec: pdf-text-extraction / Requirement: Texto nativo por página / Scenario: Factura de dos páginas con texto nativo
    @Test
    void facturaDeDosPaginasConTextoNativo() {
        ProcessedDocument document = processed(extractor.process(
                TestPdfs.nativeText("Factura F-2026/001", "TOTAL 181,50"), "factura.pdf"));

        assertThat(document.pageTexts().keySet()).containsExactly(1, 2);
        assertThat(document.pageTexts().get(1)).contains("Factura F-2026/001");
        assertThat(document.pageTexts().get(2)).contains("TOTAL 181,50");
        assertThat(document.pages()).extracting(ProcessedPage::source)
                .containsExactly(TextSource.NATIVE, TextSource.NATIVE);
        assertThat(document.pages()).extracting(ProcessedPage::ocrDpi).containsOnlyNulls();
        assertThat(ocr.requests()).isEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Compatibilidad con el contrato del extractor / Scenario: Mapa inmutable
    @Test
    void mapaInmutableDeUnDocumentoProcesado() {
        Map<Integer, String> texts = processed(extractor.process(
                TestPdfs.nativeText("Factura F-2026/001", "TOTAL 181,50"), "factura.pdf")).pageTexts();

        assertThatThrownBy(() -> texts.put(3, "x")).isInstanceOf(UnsupportedOperationException.class);
    }

    // Spec: pdf-text-extraction / Requirement: Texto nativo por página / Scenario: Caracteres españoles conservados
    @Test
    void caracteresEspanolesConservados() {
        ProcessedDocument document = processed(
                extractor.process(TestPdfs.nativeText("Albarán nº ALB-0457 - Cañerías Peña"), "a.pdf"));

        assertThat(document.pageTexts().get(1)).contains("Albarán nº ALB-0457 - Cañerías Peña");
    }

    // Spec: pdf-text-extraction / Requirement: Texto nativo por página / Scenario: Varias líneas
    @Test
    void variasLineas() {
        ProcessedDocument document = processed(
                extractor.process(TestPdfs.nativeText("Base imponible 150,00\nIVA 21% 31,50"), "f.pdf"));

        assertThat(document.pageTexts().get(1)).contains("Base imponible 150,00\nIVA 21% 31,50").doesNotContain("\r");
    }

    // Spec: pdf-text-extraction / Requirement: Detección de páginas sin texto útil / Scenario: Exactamente el umbral
    @Test
    void exactamenteElUmbral() {
        ProcessedDocument document = processed(extractor.process(TestPdfs.nativeText("ABCDE 12345"), "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.NATIVE);
        assertThat(ocr.requests()).isEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Detección de páginas sin texto útil / Scenario: Umbral configurado
    @Test
    void umbralConfigurado() {
        PdfTextExtractor lowThreshold = new PdfTextExtractor(TestProperties.minNativeChars(3), ocr);

        ProcessedDocument document = processed(lowThreshold.process(TestPdfs.nativeText("Pág. 1"), "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.NATIVE);
        assertThat(ocr.requests()).isEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: PDF que exigen contraseña / Scenario: Solo contraseña de propietario
    @Test
    void soloContrasenaDePropietario() {
        byte[] pdf = TestPdfs.builder().nativePage("Factura F-2026/001").buildEncrypted("", "propietario");

        ProcessedDocument document = processed(extractor.process(pdf, "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.NATIVE);
        assertThat(document.pageTexts().get(1)).contains("Factura F-2026/001");
    }

    // Spec: pdf-text-extraction / Requirement: Número de páginas / Scenario: Exactamente el máximo de páginas
    @Test
    void exactamenteElMaximoDePaginas() {
        String[] texts = new String[50];
        for (int n = 1; n <= 50; n++) {
            texts[n - 1] = "Página de prueba nº " + n;
        }

        ProcessedDocument document = processed(extractor.process(TestPdfs.nativeText(texts), "f.pdf"));

        assertThat(document.pages()).hasSize(50).allMatch(page -> page.source() == TextSource.NATIVE);
        assertThat(document.pageTexts().get(50)).contains("Página de prueba nº 50");
    }

    // Spec: pdf-text-extraction / Requirement: Entrada del procesamiento / Scenario: Mismo resultado con bytes y con flujo
    @Test
    void mismoResultadoConBytesYConFlujo() {
        byte[] pdf = TestPdfs.nativeText("Factura F-2026/001");
        PdfFileValidationTest.CountingInputStream stream = new PdfFileValidationTest.CountingInputStream(pdf);

        ProcessedDocument fromBytes = processed(extractor.process(pdf, "factura.pdf"));
        ProcessedDocument fromStream = processed(extractor.process(stream, "factura.pdf"));

        assertThat(fromStream.pages()).isEqualTo(fromBytes.pages());
        assertThat(fromStream.pageTexts().get(1)).contains("Factura F-2026/001");
        assertThat(stream.closed).isFalse();
    }

    // Spec: pdf-text-extraction / Requirement: Entrada del procesamiento / Scenario: La extensión no cuenta
    @Test
    void laExtensionNoCuenta() {
        ProcessedDocument document =
                processed(extractor.process(TestPdfs.nativeText("Albarán ALB-0457"), "documento.txt"));

        assertThat(document.metadata().fileName()).isEqualTo("documento.txt");
        assertThat(document.metadata().ocrPages()).isEqualTo(List.of());
    }

    static ProcessedDocument processed(PdfProcessingOutcome outcome) {
        assertThat(outcome).isInstanceOf(PdfProcessingOutcome.Processed.class);
        return ((PdfProcessingOutcome.Processed) outcome).document();
    }
}
