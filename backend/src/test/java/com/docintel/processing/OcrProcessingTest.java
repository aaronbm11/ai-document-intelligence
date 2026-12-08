package com.docintel.processing;

import static com.docintel.processing.NativeTextExtractionTest.processed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** OCR de las páginas sin texto útil con un motor de OCR falso. */
class OcrProcessingTest {

    private final FakeOcrEngine ocr = new FakeOcrEngine();
    private final PdfTextExtractor extractor = new PdfTextExtractor(ProcessingProperties.defaults(), ocr);

    // Spec: pdf-text-extraction / Requirement: Detección de páginas sin texto útil / Scenario: Un carácter por debajo del umbral
    @Test
    void unCaracterPorDebajoDelUmbral() {
        ocr.text(1, "ABCD 12345 TOTAL");

        ProcessedDocument document = processed(extractor.process(TestPdfs.nativeText("ABCD 12345"), "f.pdf"));

        assertThat(ocr.requestedPages()).containsExactly(1);
        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.OCR);
        assertThat(document.pages().get(0).text()).isEqualTo("ABCD 12345 TOTAL");
    }

    // Spec: pdf-text-extraction / Requirement: OCR de las páginas sin texto útil / Scenario: Página escaneada entre páginas nativas
    @Test
    void paginaEscaneadaEntrePaginasNativas() {
        ocr.text(2, "TOTAL 181,50");

        ProcessedDocument document = processed(extractor.process(TestPdfs.threePagesWithScannedSecond(), "f.pdf"));

        assertThat(ocr.requestedPages()).containsExactly(2);
        assertThat(sources(document)).containsExactly(
                Map.entry(1, TextSource.NATIVE), Map.entry(2, TextSource.OCR), Map.entry(3, TextSource.NATIVE));
        assertThat(document.pageTexts().get(2)).isEqualTo("TOTAL 181,50");
        assertThat(document.pages().get(1).ocrDpi()).isEqualTo(300);
        assertThat(document.warnings()).isEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: OCR de las páginas sin texto útil / Scenario: El texto del OCR sustituye al residual
    @Test
    void elTextoDelOcrSustituyeAlResidual() {
        ocr.text(1, "Pág. 1\nTOTAL 181,50");
        byte[] pdf = TestPdfs.builder().nativeWithImagePage("Pág. 1", "TOTAL 181,50").build();

        ProcessedDocument document = processed(extractor.process(pdf, "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.OCR);
        assertThat(document.pages().get(0).text()).isEqualTo("Pág. 1\nTOTAL 181,50");
    }

    // Spec: pdf-text-extraction / Requirement: Límite de tamaño de la imagen renderizada / Scenario: Página A4 al DPI configurado
    @Test
    void paginaA4AlDpiConfigurado() {
        ocr.text(1, "TOTAL 181,50");

        ProcessedDocument document = processed(
                extractor.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "f.pdf"));

        assertThat(ocr.requests()).singleElement().satisfies(request -> {
            assertThat(request.dpi()).isEqualTo(300);
            assertThat(request.width()).isCloseTo(2479, Offset.offset(1));
            assertThat(request.height()).isCloseTo(3508, Offset.offset(1));
        });
        assertThat(document.pages().get(0).ocrDpi()).isEqualTo(300);
    }

    // Spec: pdf-text-extraction / Requirement: Límite de tamaño de la imagen renderizada / Scenario: Página grande con DPI reducido
    @Test
    void paginaGrandeConDpiReducido() {
        ocr.text(1, "TOTAL 181,50");

        ProcessedDocument document = processed(extractor.process(
                TestPdfs.builder().scannedPage("TOTAL 181,50", TestPdfs.A1).build(), "f.pdf"));

        assertThat(ocr.requests()).singleElement().satisfies(request -> {
            assertThat(request.dpi()).isEqualTo(227);
            assertThat(request.width()).isCloseTo(5309, Offset.offset(1));
            assertThat(request.height()).isCloseTo(7516, Offset.offset(1));
            assertThat((long) request.width() * request.height()).isLessThanOrEqualTo(40_000_000L);
        });
        assertThat(document.warnings()).extracting(ProcessingWarning::code)
                .doesNotContain(WarningCode.OCR_PAGE_TOO_LARGE);
        assertThat(document.pages().get(0).ocrDpi()).isEqualTo(227);
    }

    // Spec: pdf-text-extraction / Requirement: Límite de tamaño de la imagen renderizada / Scenario: Página demasiado grande
    @Test
    void paginaDemasiadoGrande() {
        byte[] pdf = TestPdfs.builder()
                .nativePage("Factura F-2026/001")
                .scannedPage("TOTAL 181,50", TestPdfs.MAX_PDF_PAGE)
                .build();

        ProcessedDocument document = processed(extractor.process(pdf, "f.pdf"));

        assertThat(ocr.requests()).isEmpty();
        assertThat(document.pages().get(1).source()).isEqualTo(TextSource.EMPTY);
        assertThat(document.pages().get(1).text()).isEmpty();
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .containsExactly(tuple(WarningCode.OCR_PAGE_TOO_LARGE, 2));
        assertThat(document.metadata().ocrPages()).containsExactly(2);
        assertThat(document.pages()).extracting(ProcessedPage::ocrDpi).containsOnlyNulls();
    }

    // Spec: pdf-text-extraction / Requirement: Límite de tamaño de la imagen renderizada / Scenario: Límite configurado
    @Test
    void limiteConfigurado() {
        PdfTextExtractor limited = new PdfTextExtractor(TestProperties.maxImagePixels(1_000_000L), ocr);

        ProcessedDocument document = processed(
                limited.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.EMPTY);
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .contains(tuple(WarningCode.OCR_PAGE_TOO_LARGE, 1));
        assertThat(ocr.requests()).isEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Fallo del OCR no interrumpe el procesamiento / Scenario: OCR no disponible
    @Test
    void ocrNoDisponible() {
        ocr.result(2, OcrResult.unavailable("tesseract no encontrado"));

        ProcessedDocument document = processed(extractor.process(TestPdfs.threePagesWithScannedSecond(), "f.pdf"));

        assertThat(sources(document)).containsExactly(
                Map.entry(1, TextSource.NATIVE), Map.entry(2, TextSource.EMPTY), Map.entry(3, TextSource.NATIVE));
        assertThat(document.pageTexts().get(2)).isEmpty();
        assertThat(document.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.code()).isEqualTo(WarningCode.OCR_UNAVAILABLE);
            assertThat(warning.page()).isEqualTo(2);
            assertThat(warning.message()).contains("tesseract no encontrado");
        });
    }

    // Spec: pdf-text-extraction / Requirement: Fallo del OCR no interrumpe el procesamiento / Scenario: OCR falla o agota el tiempo
    @ParameterizedTest
    @CsvSource({"FAILED, OCR_FAILED", "TIMEOUT, OCR_TIMEOUT"})
    void ocrFallaOAgotaElTiempo(OcrStatus status, WarningCode expected) {
        ocr.result(1, new OcrResult(status, "", "motivo"));

        ProcessedDocument document = processed(
                extractor.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.EMPTY);
        assertThat(document.pages().get(0).text()).isEmpty();
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .contains(tuple(expected, 1));
    }

    // Spec: pdf-text-extraction / Requirement: Fallo del OCR no interrumpe el procesamiento / Scenario: El OCR lanza una excepción
    @Test
    void elOcrLanzaUnaExcepcion() {
        ocr.failWith(1, new IllegalStateException("fallo interno")).text(2, "TOTAL 181,50");

        ProcessedDocument document = processed(extractor.process(twoScannedPages(), "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.EMPTY);
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .containsExactly(tuple(WarningCode.OCR_FAILED, 1));
        assertThat(document.pages().get(1).source()).isEqualTo(TextSource.OCR);
        assertThat(document.pages().get(1).text()).isEqualTo("TOTAL 181,50");
    }

    // Spec: pdf-text-extraction / Requirement: Fallo del OCR no interrumpe el procesamiento / Scenario: El renderizado falla
    @Test
    void elRenderizadoFalla() {
        ocr.text(2, "TOTAL 181,50");
        PdfTextExtractor withFailingRenderer = new PdfTextExtractor(
                ProcessingProperties.defaults(), ocr, new FailingPageRenderer().failOn(1));

        ProcessedDocument document = processed(withFailingRenderer.process(twoScannedPages(), "f.pdf"));

        ProcessedPage first = document.pages().get(0);
        assertThat(first.source()).isEqualTo(TextSource.EMPTY);
        assertThat(first.text()).isEmpty();
        assertThat(first.ocrDpi()).isNull();
        assertThat(document.pages().get(1).source()).isEqualTo(TextSource.OCR);
        assertThat(document.pages().get(1).text()).isEqualTo("TOTAL 181,50");
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .containsExactly(tuple(WarningCode.OCR_FAILED, 1));
        assertThat(ocr.requestedPages()).containsExactly(2);
    }

    // Spec: pdf-text-extraction / Requirement: Fallo del OCR no interrumpe el procesamiento / Scenario: OCR sin texto
    @Test
    void ocrSinTexto() {
        ocr.text(1, " \n\t");

        ProcessedDocument document = processed(
                extractor.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "f.pdf"));

        assertThat(document.pages().get(0).source()).isEqualTo(TextSource.EMPTY);
        assertThat(document.pages().get(0).text()).isEmpty();
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .contains(tuple(WarningCode.OCR_NO_TEXT, 1));
    }

    // Spec: pdf-text-extraction / Requirement: Documento sin texto / Scenario: Todas las páginas vacías
    @Test
    void todasLasPaginasVacias() {
        ocr.byDefault(OcrResult.unavailable("no instalado"));

        ProcessedDocument document = processed(extractor.process(TestPdfs.blank(2), "f.pdf"));

        assertThat(document.pageTexts()).containsExactly(Map.entry(1, ""), Map.entry(2, ""));
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .containsExactly(
                        tuple(WarningCode.OCR_UNAVAILABLE, 1),
                        tuple(WarningCode.OCR_UNAVAILABLE, 2),
                        tuple(WarningCode.NO_TEXT_IN_DOCUMENT, null));
    }

    // Spec: pdf-text-extraction / Requirement: Documento sin texto / Scenario: Una página con texto basta
    @Test
    void unaPaginaConTextoBasta() {
        ocr.byDefault(OcrResult.unavailable("no instalado"));

        ProcessedDocument document = processed(extractor.process(TestPdfs.threePagesWithScannedSecond(), "f.pdf"));

        assertThat(document.warnings()).extracting(ProcessingWarning::code)
                .doesNotContain(WarningCode.NO_TEXT_IN_DOCUMENT);
    }

    // Spec: pdf-text-extraction / Requirement: Metadatos del procesamiento / Scenario: Metadatos con una página escaneada
    @Test
    void metadatosConUnaPaginaEscaneada() {
        ocr.byDefault(OcrResult.unavailable("no instalado"));
        byte[] pdf = TestPdfs.threePagesWithScannedSecond();

        ProcessingMetadata metadata = processed(extractor.process(pdf, "factura.pdf")).metadata();

        assertThat(metadata.fileName()).isEqualTo("factura.pdf");
        assertThat(metadata.sizeBytes()).isEqualTo(pdf.length);
        assertThat(metadata.pageCount()).isEqualTo(3);
        assertThat(metadata.ocrPages()).containsExactly(2);
        assertThat(metadata.duration()).isGreaterThanOrEqualTo(Duration.ZERO);
    }

    // Spec: pdf-text-extraction / Requirement: Metadatos del procesamiento / Scenario: Sin páginas escaneadas
    @Test
    void sinPaginasEscaneadas() {
        ProcessingMetadata metadata = processed(
                extractor.process(TestPdfs.nativeText("Factura F-2026/001", "TOTAL 181,50"), null)).metadata();

        assertThat(metadata.ocrPages()).isEqualTo(List.of());
        assertThat(metadata.fileName()).isNull();
    }

    // --- Argumentos de los avisos (add-api-i18n) ---

    // Spec: pdf-text-extraction / Requirement: Argumentos de los avisos / Scenario: Aviso de OCR con su página
    @Test
    void avisoDeOcrConSuPagina() {
        ocr.result(2, OcrResult.unavailable("tesseract no encontrado"));

        ProcessedDocument document = processed(extractor.process(TestPdfs.threePagesWithScannedSecond(), "f.pdf"));

        assertThat(document.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.code()).isEqualTo(WarningCode.OCR_UNAVAILABLE);
            assertThat(warning.page()).isEqualTo(2);
            assertThat(warning.args()).containsExactly("2");
            assertThat(warning.message()).contains("tesseract no encontrado");
        });
    }

    // Spec: pdf-text-extraction / Requirement: Argumentos de los avisos / Scenario: Fallo del OCR por excepción
    @Test
    void falloDelOcrPorExcepcion() {
        ocr.failWith(1, new IllegalStateException("fallo del motor")).text(2, "TOTAL 181,50");

        ProcessedDocument document = processed(extractor.process(twoScannedPages(), "f.pdf"));

        assertThat(document.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.code()).isEqualTo(WarningCode.OCR_FAILED);
            assertThat(warning.page()).isEqualTo(1);
            assertThat(warning.args()).containsExactly("1");
            assertThat(warning.args()).noneSatisfy(arg -> assertThat(arg).contains("IllegalStateException"));
            assertThat(warning.args()).noneSatisfy(arg -> assertThat(arg).contains("fallo del motor"));
        });
    }

    // Spec: pdf-text-extraction / Requirement: Argumentos de los avisos / Scenario: Página demasiado grande con sus límites
    @Test
    void paginaDemasiadoGrandeConSusLimites() {
        byte[] pdf = TestPdfs.builder()
                .nativePage("Factura F-2026/001")
                .scannedPage("TOTAL 181,50", TestPdfs.MAX_PDF_PAGE)
                .build();

        ProcessedDocument document = processed(extractor.process(pdf, "f.pdf"));

        assertThat(document.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.code()).isEqualTo(WarningCode.OCR_PAGE_TOO_LARGE);
            assertThat(warning.page()).isEqualTo(2);
            assertThat(warning.args()).containsExactly("2", "40000000", "150");
        });
    }

    // Spec: pdf-text-extraction / Requirement: Argumentos de los avisos / Scenario: Documento sin texto
    @Test
    void documentoSinTextoConSusArgumentos() {
        ocr.byDefault(OcrResult.unavailable("no instalado"));

        ProcessedDocument document = processed(extractor.process(TestPdfs.blank(2), "f.pdf"));

        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::args)
                .containsExactly(
                        tuple(WarningCode.OCR_UNAVAILABLE, List.of("1")),
                        tuple(WarningCode.OCR_UNAVAILABLE, List.of("2")),
                        tuple(WarningCode.NO_TEXT_IN_DOCUMENT, List.of()));
    }

    // --- Registro del detalle de los avisos (add-api-i18n) ---

    /** Líneas de la salida capturada con un aviso del procesado. */
    static List<String> warningLines(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains("Aviso del procesado")).toList();
    }

    // Spec: pdf-text-extraction / Requirement: Registro del detalle de los avisos / Scenario: Detalle del OCR en el log
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void detalleDelOcrEnElLog(CapturedOutput output) {
        ocr.result(2, OcrResult.unavailable("tesseract no encontrado"));

        processed(extractor.process(TestPdfs.threePagesWithScannedSecond(), "factura-cliente-secreto.pdf"));

        assertThat(warningLines(output)).anySatisfy(line -> assertThat(line)
                .contains("WARN", "OCR_UNAVAILABLE", "página=2", "tesseract no encontrado"));
        assertThat(output.getAll())
                .doesNotContain("factura-cliente-secreto", "Factura F-2026/001", "Gracias por su confianza");
    }

    // Spec: pdf-text-extraction / Requirement: Registro del detalle de los avisos / Scenario: Detalle largo recortado
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void detalleLargoRecortado(CapturedOutput output) {
        ocr.result(1, OcrResult.failed("Failed loading language 'spa'" + "x".repeat(2000)));

        processed(extractor.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "f.pdf"));

        assertThat(output.getAll()).contains("OCR_FAILED", "Failed loading language 'spa'")
                .doesNotContain("x".repeat(501));
    }

    // Spec: pdf-text-extraction / Requirement: Registro del detalle de los avisos / Scenario: Excepción del OCR sin su mensaje
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void excepcionDelOcrSinSuMensaje(CapturedOutput output) {
        ocr.failWith(1, new IllegalStateException("fallo con F-2026/001"));

        processed(extractor.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "f.pdf"));

        assertThat(output.getAll()).contains("OCR_FAILED", "IllegalStateException")
                .doesNotContain("F-2026/001", "\tat ");
    }

    // Spec: pdf-text-extraction / Requirement: Registro del detalle de los avisos / Scenario: Avisos sin página ni detalle
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void avisosSinPaginaNiDetalle(CapturedOutput output) {
        ocr.byDefault(OcrResult.unavailable(null));

        processed(extractor.process(TestPdfs.blank(2), "f.pdf"));

        List<String> lines = warningLines(output);
        assertThat(lines).hasSize(3).allSatisfy(line -> assertThat(line).contains("WARN").doesNotContain("detalle="));
        assertThat(lines.get(0)).contains("OCR_UNAVAILABLE", "página=1");
        assertThat(lines.get(1)).contains("OCR_UNAVAILABLE", "página=2");
        assertThat(lines.get(2)).contains("NO_TEXT_IN_DOCUMENT").doesNotContain("página=");
    }

    // Spec: pdf-text-extraction / Requirement: Registro del detalle de los avisos / Scenario: Detalle de varias líneas en una sola línea
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void detalleDeVariasLineasEnUnaSolaLinea(CapturedOutput output) {
        ocr.result(1, OcrResult.failed("Error opening data file\nPlease make sure the TESSDATA_PREFIX\r\nis set"));

        processed(extractor.process(TestPdfs.builder().scannedPage("TOTAL 181,50").build(), "f.pdf"));

        List<String> lines = warningLines(output).stream().filter(line -> line.contains("OCR_FAILED")).toList();
        assertThat(lines).singleElement().satisfies(line -> assertThat(line)
                .contains("Error opening data file Please make sure the TESSDATA_PREFIX is set")
                .doesNotContain("\r"));
        assertThat(output.getAll().lines().filter(line -> line.contains("TESSDATA_PREFIX"))).hasSize(1);
    }

    private static byte[] twoScannedPages() {
        return TestPdfs.builder().scannedPage("Factura F-2026/001").scannedPage("TOTAL 181,50").build();
    }

    private static Map<Integer, TextSource> sources(ProcessedDocument document) {
        Map<Integer, TextSource> sources = new java.util.LinkedHashMap<>();
        document.pages().forEach(page -> sources.put(page.number(), page.source()));
        return sources;
    }

    // Spec: processing-progress / Requirement: Aviso de cada página con OCR / Scenario: Página demasiado grande para el OCR
    @Test
    void paginaDemasiadoGrandeSinAvisoDeOcr() {
        byte[] pdf = TestPdfs.builder()
                .nativePage("Factura F-2026/001")
                .scannedPage("TOTAL 181,50", TestPdfs.MAX_PDF_PAGE)
                .build();
        List<Integer> notified = new ArrayList<>();

        ProcessedDocument document = processed(
                extractor.process(pdf, "f.pdf", (page, pageCount) -> notified.add(page)));

        assertThat(notified).isEmpty();
        assertThat(document.warnings()).extracting(ProcessingWarning::code, ProcessingWarning::page)
                .containsExactly(tuple(WarningCode.OCR_PAGE_TOO_LARGE, 2));
    }

    // Spec: processing-progress / Requirement: Aviso de cada página con OCR
    @Test
    void avisoAntesDeRenderizarCadaPagina() {
        List<String> events = new ArrayList<>();
        PdfTextExtractor failing = new PdfTextExtractor(ProcessingProperties.defaults(), ocr,
                (document, pageIndex, dpi) -> {
                    events.add("render " + (pageIndex + 1));
                    throw new IllegalStateException("fallo al renderizar");
                });

        failing.process(TestPdfs.blank(2), "f.pdf",
                (page, pageCount) -> events.add("aviso " + page + " de " + pageCount));

        assertThat(events).containsExactly("aviso 1 de 2", "render 1", "aviso 2 de 2", "render 2");
    }
}
