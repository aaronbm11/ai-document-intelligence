package com.docintel.extraction;

import static com.docintel.extraction.ExtractionFailureReason.AUTHENTICATION_FAILED;
import static com.docintel.extraction.ExtractionFailureReason.EMPTY_RESPONSE;
import static com.docintel.extraction.ExtractionFailureReason.INVALID_RESPONSE;
import static com.docintel.extraction.ExtractionFailureReason.NOT_CONFIGURED;
import static com.docintel.extraction.ExtractionFailureReason.PROVIDER_UNAVAILABLE;
import static com.docintel.extraction.ExtractionFailureReason.RATE_LIMITED;
import static com.docintel.extraction.ExtractionFailureReason.REFUSED;
import static com.docintel.extraction.ExtractionFailureReason.REQUEST_REJECTED;
import static com.docintel.extraction.ExtractionFailureReason.TIMEOUT;
import static com.docintel.extraction.ExtractionFailureReason.TRUNCATED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExtractionFailureTest {

    // Spec: extraction-schema / Requirement: Fallo del extractor / Scenario: Catálogo de motivos
    @Test
    void catalogoDeMotivos() {
        assertThat(ExtractionFailureReason.values()).containsExactly(
                NOT_CONFIGURED, AUTHENTICATION_FAILED, REQUEST_REJECTED, RATE_LIMITED, PROVIDER_UNAVAILABLE,
                TIMEOUT, TRUNCATED, REFUSED, EMPTY_RESPONSE, INVALID_RESPONSE);
        assertThat(Arrays.stream(ExtractionFailureReason.values()).filter(ExtractionFailureReason::retryable))
                .containsExactly(RATE_LIMITED, PROVIDER_UNAVAILABLE, TIMEOUT);
    }

    // Spec: extraction-schema / Requirement: Fallo del extractor / Scenario: Motivo nulo o mensaje en blanco rechazados
    @Test
    void motivoNuloOMensajeEnBlancoRechazados() {
        assertThatThrownBy(() -> new ExtractionFailedException(null, "fallo", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExtractionFailedException(TIMEOUT, "  ", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExtractionFailedException(TIMEOUT, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: extraction-schema / Requirement: Fallo del extractor / Scenario: Metadatos opcionales del fallo
    @Test
    void metadatosOpcionalesDelFallo() {
        ExtractionMetadata metadata = new ExtractionMetadata(
                "anthropic", "modelo-de-prueba", "invoice/v1", 1200, 16000, 9000, new BigDecimal("0.3248"));

        ExtractionFailedException truncated = new ExtractionFailedException(TRUNCATED, "truncada", metadata);
        ExtractionFailedException rateLimited = new ExtractionFailedException(RATE_LIMITED, "límite", null);

        assertThat(truncated.metadata()).containsSame(metadata);
        assertThat(truncated.reason()).isEqualTo(TRUNCATED);
        assertThat(truncated.getMessage()).isEqualTo("truncada");
        assertThat(rateLimited.metadata()).isEmpty();
    }

    // Spec: extraction-schema / Requirement: Fallo del extractor
    @Test
    void laExcepcionNuncaTieneCausa() {
        ExtractionFailedException failure = new ExtractionFailedException(TIMEOUT, "tiempo agotado", null);

        assertThat(failure.getCause()).isNull();
        assertThatThrownBy(() -> failure.initCause(new RuntimeException("otra")))
                .isInstanceOf(IllegalStateException.class);
    }

    // Spec: extraction-schema / Requirement: Fallo del extractor / Scenario: Fallo propagado por el servicio
    @Test
    void falloPropagadoPorElServicio() {
        ExtractionFailedException failure = new ExtractionFailedException(TIMEOUT, "tiempo agotado", null);
        FakeDocumentExtractor extractor = FakeDocumentExtractor.failingWith(failure);
        ExtractionService service = new ExtractionService(extractor);

        assertThatThrownBy(() -> service.process(
                        new ClassificationResult(List.of(DocumentType.INVOICE), "Factura"),
                        Map.of(1, "FACTURA Nº F-2026/001")))
                .isSameAs(failure);
        assertThat(extractor.invocationCount()).isEqualTo(1);
    }

    // Spec: extraction-schema / Requirement: Fallo del extractor / Scenario: Documento no soportado sin invocar al extractor que falla
    @Test
    void documentoNoSoportadoSinInvocarAlExtractorQueFalla() {
        FakeDocumentExtractor extractor = FakeDocumentExtractor.failingWith(
                new ExtractionFailedException(TIMEOUT, "tiempo agotado", null));
        ExtractionService service = new ExtractionService(extractor);

        ExtractionOutcome outcome = service.process(
                new ClassificationResult(List.of(DocumentType.UNSUPPORTED), "Contrato"),
                Map.of(1, "CONTRATO DE ARRENDAMIENTO"));

        assertThat(outcome.decision()).isInstanceOf(RoutingDecision.Unsupported.class);
        assertThat(outcome.extraction()).isEmpty();
        assertThat(extractor.invocationCount()).isZero();
    }
}
