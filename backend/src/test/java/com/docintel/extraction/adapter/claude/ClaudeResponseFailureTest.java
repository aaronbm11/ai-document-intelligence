package com.docintel.extraction.adapter.claude;

import static com.docintel.extraction.DocumentType.DELIVERY_NOTE;
import static com.docintel.extraction.DocumentType.INVOICE;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.RawFixtures;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Respuestas no utilizables y motivos de parada distintos de {@code end_turn}, contra el servidor HTTP falso. */
class ClaudeResponseFailureTest extends FakeApiTestSupport {

    private static final String INVOICE_JSON =
            RawFixtures.load(RawFixtures.INVOICE_F_2026_001).toString();

    private ExtractionFailedException extractInvoiceFailing() {
        ClaudeDocumentExtractor extractor = extractor();
        return failure(() -> extractor.extract(INVOICE, invoicePages()));
    }

    private static void assertTokens(ExtractionFailedException failure, long input, long output) {
        assertThat(failure.metadata()).hasValueSatisfying(metadata -> {
            assertThat(metadata.inputTokens()).isEqualTo(input);
            assertThat(metadata.outputTokens()).isEqualTo(output);
        });
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: Texto que no es JSON
    @Test
    void textoQueNoEsJson() {
        api.enqueue(ClaudeResponses.message().text("Aquí tienes la factura: {\"number\":").response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertTokens(failure, 1200, 350);
        assertThat(failure.getCause()).isNull();
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: JSON entre vallas de código
    @Test
    void jsonEntreVallasDeCodigo() {
        api.enqueue(ClaudeResponses.message().text("```json\n" + INVOICE_JSON + "\n```").response());

        assertThat(extractInvoiceFailing().reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: JSON que no cumple el esquema
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void jsonQueNoCumpleElEsquema(CapturedOutput output) {
        api.enqueue(ClaudeResponses.message().text("{\"number\": \"F-2026/001\"}").response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertThat(failure.metadata()).isPresent();
        assertThat(failure.getMessage()).contains("number").doesNotContain("F-2026/001");
        assertThat(output.getAll()).doesNotContain("F-2026/001");
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: Firma false en la respuesta
    @Test
    void firmaFalseEnLaRespuesta() {
        ObjectNode raw = RawFixtures.set(RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457),
                "receiptSignaturePresent", false, 1, "Firma:");
        api.enqueue(ClaudeResponses.deliveryNote(raw).response());
        ClaudeDocumentExtractor extractor = extractor();

        ExtractionFailedException failure = failure(() -> extractor.extract(DELIVERY_NOTE, deliveryNotePages()));

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertThat(failure.metadata()).isPresent();
        assertThat(failure.getMessage()).contains("receiptSignaturePresent");
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: Raíz que no es un objeto
    @Test
    void raizQueNoEsUnObjeto() {
        api.enqueue(ClaudeResponses.message().text("[]").response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertThat(failure.metadata()).isPresent();
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: Sin bloques de contenido
    @Test
    void sinBloquesDeContenido() {
        api.enqueue(ClaudeResponses.message().usage(1200, 0).response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.EMPTY_RESPONSE);
        assertTokens(failure, 1200, 0);
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: Solo pensamiento o texto en blanco
    @Test
    void soloPensamientoOTextoEnBlanco() {
        api.enqueue(ClaudeResponses.message().thinking("Analizo la factura").response(),
                ClaudeResponses.message().text("  \n").response());
        ClaudeDocumentExtractor extractor = extractor();

        ExtractionFailedException onlyThinking = failure(() -> extractor.extract(INVOICE, invoicePages()));
        ExtractionFailedException blankText = failure(() -> extractor.extract(INVOICE, invoicePages()));

        assertThat(onlyThinking.reason()).isEqualTo(ExtractionFailureReason.EMPTY_RESPONSE);
        assertThat(blankText.reason()).isEqualTo(ExtractionFailureReason.EMPTY_RESPONSE);
        assertThat(api.requestCount()).isEqualTo(2);
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable / Scenario: Cuerpo HTTP ilegible
    @Test
    void cuerpoHttpIlegible() {
        api.enqueue(ClaudeResponses.html(200, "<html>Bad gateway</html>"));
        ClaudeDocumentExtractor extractor = extractor(testProperties().maxRetries(0));

        ExtractionFailedException failure = failure(() -> extractor.extract(INVOICE, invoicePages()));

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertThat(failure.metadata()).isEmpty();
        assertThat(failure.getCause()).isNull();
    }

    // Spec: claude-extraction / Requirement: Motivo de parada distinto de end_turn / Scenario: Salida truncada
    @Test
    void salidaTruncada() {
        api.enqueue(ClaudeResponses.message().stopReason("max_tokens").text("{\"number\": {\"value\": \"F-20")
                .usage(1200, 16000).response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.TRUNCATED);
        assertThat(failure.reason().retryable()).isFalse();
        assertThat(failure.metadata()).hasValueSatisfying(metadata -> {
            assertThat(metadata.outputTokens()).isEqualTo(16000);
            assertThat(metadata.estimatedCostUsd()).isEqualByComparingTo("0.3248");
        });
        assertThat(api.requestCount()).isEqualTo(1);
    }

    // Spec: claude-extraction / Requirement: Motivo de parada distinto de end_turn / Scenario: Rechazo con categoría
    @Test
    void rechazoConCategoria() {
        api.enqueue(ClaudeResponses.message().stopReason("refusal").refusalCategory("cyber").response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.REFUSED);
        assertThat(failure.reason().retryable()).isFalse();
        assertThat(failure.metadata()).isPresent();
        assertThat(failure.getMessage()).contains("cyber");
        assertThat(api.requestCount()).isEqualTo(1);
    }

    // Spec: claude-extraction / Requirement: Motivo de parada distinto de end_turn / Scenario: Rechazo sin detalle
    @Test
    void rechazoSinDetalle() {
        api.enqueue(ClaudeResponses.message().stopReason("refusal").usage(1200, 350).response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.REFUSED);
        assertThat(failure.getMessage()).isNotBlank();
        assertTokens(failure, 1200, 350);
    }

    // Spec: claude-extraction / Requirement: Motivo de parada distinto de end_turn / Scenario: Otro motivo de parada
    @Test
    void otroMotivoDeParada() {
        api.enqueue(ClaudeResponses.invoice().stopReason("tool_use").usage(1200, 350).response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertTokens(failure, 1200, 350);
        assertThat(api.requestCount()).isEqualTo(1);
    }

    // Spec: claude-extraction / Requirement: Motivo de parada distinto de end_turn
    @Test
    void motivoDeParadaAusente() {
        api.enqueue(ClaudeResponses.invoice().stopReason(null).response());

        assertThat(extractInvoiceFailing().reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable
    @Test
    void propiedadQueFaltaNombradaEnElMensaje() {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        raw.remove("series");
        api.enqueue(ClaudeResponses.invoice(raw).response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertThat(failure.getMessage()).contains("series");
    }

    // Spec: claude-extraction / Requirement: Respuesta no utilizable
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void propiedadNoPrevistaSinCopiarSuNombre(CapturedOutput output) {
        String longName = "Suministros_Levante_SL_" + "y".repeat(500);
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        raw.set(longName, RawFixtures.field("F-2026/001", 1, "FACTURA Nº F-2026/001"));
        ((ObjectNode) raw.get("issuer")).set(longName, RawFixtures.absentField());
        api.enqueue(ClaudeResponses.invoice(raw).response());

        ExtractionFailedException failure = extractInvoiceFailing();

        assertThat(failure.reason()).isEqualTo(ExtractionFailureReason.INVALID_RESPONSE);
        assertThat(failure.getMessage()).contains(ClaudeDocumentExtractor.UNKNOWN_PROPERTY)
                .contains("issuer." + ClaudeDocumentExtractor.UNKNOWN_PROPERTY)
                .doesNotContain("yyyy").doesNotContain("Suministros");
        assertThat(output.getAll()).doesNotContain("yyyy").doesNotContain("Suministros_Levante");
    }
}
