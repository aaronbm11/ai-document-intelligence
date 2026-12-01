package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Construcción y validación de los tipos públicos del módulo processing. */
class ProcessingModelTest {

    private static final ProcessingMetadata META_2 =
            new ProcessingMetadata("f.pdf", 100, 2, List.of(), Duration.ZERO);

    private static ProcessedDocument twoPages() {
        return new ProcessedDocument(
                List.of(new ProcessedPage(1, "uno", TextSource.NATIVE, null),
                        new ProcessedPage(2, "dos", TextSource.OCR, 300)),
                List.of(),
                META_2);
    }

    // Spec: pdf-text-extraction / Requirement: Compatibilidad con el contrato del extractor / Scenario: Mapa inmutable
    @Test
    void pageTextsEsInmutableYOrdenado() {
        Map<Integer, String> texts = twoPages().pageTexts();

        assertThat(texts).containsExactly(Map.entry(1, "uno"), Map.entry(2, "dos"));
        assertThatThrownBy(() -> texts.put(3, "x")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void processedPageOcrDpiNuloOMayorQueCero() {
        assertThatCode(() -> new ProcessedPage(1, "", TextSource.EMPTY, null)).doesNotThrowAnyException();
        assertThatCode(() -> new ProcessedPage(1, "", TextSource.EMPTY, 227)).doesNotThrowAnyException();
        assertThatCode(() -> new ProcessedPage(1, "x", TextSource.OCR, 1)).doesNotThrowAnyException();
        assertThatThrownBy(() -> new ProcessedPage(1, "", TextSource.EMPTY, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedPage(1, "x", TextSource.NATIVE, 300))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedPage(1, "x", TextSource.OCR, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void processedPageRechazaDatosNoValidos() {
        assertThatThrownBy(() -> new ProcessedPage(0, "x", TextSource.NATIVE, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedPage(1, null, TextSource.NATIVE, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedPage(1, "x", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedPage(1, "x", TextSource.EMPTY, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void processedDocumentCopiaListasYCompruebaNumeracion() {
        List<ProcessedPage> pages = new ArrayList<>(List.of(
                new ProcessedPage(1, "uno", TextSource.NATIVE, null),
                new ProcessedPage(2, "dos", TextSource.NATIVE, null)));
        ProcessedDocument document = new ProcessedDocument(pages, List.of(), META_2);
        pages.clear();

        assertThat(document.pages()).hasSize(2);
        assertThatThrownBy(() -> new ProcessedDocument(
                        List.of(new ProcessedPage(2, "dos", TextSource.NATIVE, null),
                                new ProcessedPage(1, "uno", TextSource.NATIVE, null)),
                        List.of(), META_2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedDocument(
                        List.of(new ProcessedPage(1, "uno", TextSource.NATIVE, null)), List.of(), META_2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedDocument(List.of(), List.of(), META_2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedDocument(document.pages(), null, META_2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessedDocument(document.pages(), List.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void metadataValidaSusCampos() {
        assertThat(new ProcessingMetadata(null, 0, 3, List.of(1, 3), Duration.ofMillis(5)).ocrPages())
                .containsExactly(1, 3);
        assertThatThrownBy(() -> new ProcessingMetadata("f", -1, 1, List.of(), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingMetadata("f", 1, 0, List.of(), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingMetadata("f", 1, 3, List.of(3, 1), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingMetadata("f", 1, 3, List.of(4), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingMetadata("f", 1, 3, null, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingMetadata("f", 1, 3, List.of(), Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingMetadata("f", 1, 3, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void avisosConYSinPagina() {
        assertThatCode(() -> new ProcessingWarning(WarningCode.OCR_FAILED, 1, "fallo", List.of("1")))
                .doesNotThrowAnyException();
        assertThatCode(() -> new ProcessingWarning(WarningCode.NO_TEXT_IN_DOCUMENT, null, "sin texto", List.of()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> new ProcessingWarning(WarningCode.OCR_FAILED, null, "fallo", List.of("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingWarning(WarningCode.NO_TEXT_IN_DOCUMENT, 1, "sin texto", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingWarning(WarningCode.OCR_FAILED, 0, "fallo", List.of("0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingWarning(WarningCode.OCR_FAILED, 1, " ", List.of("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessingWarning(null, 1, "x", List.of("1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(WarningCode.valueOf("OCR_PAGE_TOO_LARGE")).isNotNull();
    }

    @Test
    void resultadosDelProcesamiento() {
        assertThatThrownBy(() -> new PdfProcessingOutcome.Processed(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PdfProcessingOutcome.Rejected(null, "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PdfProcessingOutcome.Rejected(RejectionCode.NOT_A_PDF, ""))
                .isInstanceOf(IllegalArgumentException.class);
        PdfProcessingOutcome outcome = new PdfProcessingOutcome.Processed(twoPages());
        String kind = switch (outcome) {
            case PdfProcessingOutcome.Processed p -> "processed";
            case PdfProcessingOutcome.Rejected r -> "rejected";
        };
        assertThat(kind).isEqualTo("processed");
    }

    @Test
    void peticionYResultadoDeOcr() {
        BufferedImage image = new BufferedImage(10, 10, BufferedImage.TYPE_BYTE_GRAY);
        assertThatCode(() -> new OcrRequest(1, image, 300)).doesNotThrowAnyException();
        assertThatThrownBy(() -> new OcrRequest(0, image, 300)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OcrRequest(1, null, 300)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OcrRequest(1, image, 0)).isInstanceOf(IllegalArgumentException.class);

        assertThat(OcrResult.success("TOTAL").text()).isEqualTo("TOTAL");
        assertThat(OcrResult.unavailable("no está").status()).isEqualTo(OcrStatus.UNAVAILABLE);
        assertThat(OcrResult.failed("x").text()).isEmpty();
        assertThat(OcrResult.timeout("x").status()).isEqualTo(OcrStatus.TIMEOUT);
        assertThatThrownBy(() -> new OcrResult(OcrStatus.FAILED, "texto", "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OcrResult(OcrStatus.SUCCESS, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OcrResult(null, "", null)).isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: pdf-text-extraction / Requirement: Argumentos de los avisos / Scenario: Número de argumentos por código
    @Test
    void numeroDeArgumentosPorCodigo() {
        assertThat(WarningCode.OCR_UNAVAILABLE.argumentCount()).isEqualTo(1);
        assertThat(WarningCode.OCR_FAILED.argumentCount()).isEqualTo(1);
        assertThat(WarningCode.OCR_TIMEOUT.argumentCount()).isEqualTo(1);
        assertThat(WarningCode.OCR_NO_TEXT.argumentCount()).isEqualTo(1);
        assertThat(WarningCode.OCR_PAGE_TOO_LARGE.argumentCount()).isEqualTo(3);
        assertThat(WarningCode.NO_TEXT_IN_DOCUMENT.argumentCount()).isZero();
        assertThat(WarningCode.values()).hasSize(6);
    }

    // Spec: pdf-text-extraction / Requirement: Argumentos de los avisos / Scenario: Argumentos no válidos
    @Test
    void argumentosNoValidos() {
        String message = "El OCR falló en la página 3";
        List<String> withNull = new ArrayList<>();
        withNull.add(null);

        for (List<String> args : java.util.Arrays.<List<String>>asList(
                null, List.of(), List.of("3", "x"), withNull, List.of("4"))) {
            assertThatThrownBy(() -> new ProcessingWarning(WarningCode.OCR_FAILED, 3, message, args))
                    .as(String.valueOf(args))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatCode(() -> new ProcessingWarning(WarningCode.OCR_FAILED, 3, message, List.of("3")))
                .doesNotThrowAnyException();
    }

    // Spec: pdf-text-extraction / Requirement: Argumentos de los avisos / Scenario: Copia inmutable de los argumentos
    @Test
    void copiaInmutableDeLosArgumentos() {
        List<String> args = new ArrayList<>(List.of("3"));

        ProcessingWarning warning = new ProcessingWarning(WarningCode.OCR_FAILED, 3, "El OCR falló en la página 3", args);
        args.set(0, "9");

        assertThat(warning.args()).containsExactly("3");
        assertThatThrownBy(() -> warning.args().add("x")).isInstanceOf(UnsupportedOperationException.class);
    }
}
