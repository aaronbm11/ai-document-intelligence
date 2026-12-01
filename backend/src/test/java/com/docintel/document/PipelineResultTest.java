package com.docintel.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessedPage;
import com.docintel.processing.ProcessingMetadata;
import com.docintel.processing.TextSource;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import com.docintel.validation.ValidationReport;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Invariantes de {@link PipelineResult.Completed} y totales de {@link LlmUsage}. */
class PipelineResultTest {

    private static final ProcessedDocument DOCUMENT = new ProcessedDocument(
            List.of(new ProcessedPage(1, "FACTURA", TextSource.NATIVE, null)), List.of(),
            new ProcessingMetadata("f.pdf", 100, 1, List.of(), Duration.ZERO));
    private static final ClassificationResult INVOICE =
            new ClassificationResult(List.of(DocumentType.INVOICE), "Factura");
    private static final ClassificationResult UNSUPPORTED =
            new ClassificationResult(List.of(DocumentType.UNSUPPORTED), "Contrato");
    private static final ValidationReport VALID = ValidationReport.of(List.of());
    private static final ValidationReport NEEDS_REVIEW =
            ValidationReport.of(List.of(Finding.of(FindingCode.TOTAL_INCOHERENTE, "total", "total incoherente")));

    private static ExtractionResult extraction(DocumentType type) {
        String fixture = type == DocumentType.INVOICE ? RawFixtures.INVOICE_F_2026_001
                : RawFixtures.DELIVERY_NOTE_ALB_0457;
        return FakeDocumentExtractor.fromFixture(fixture).extract(type, RawFixtures.pages(fixture));
    }

    static Stream<Named<Supplier<PipelineResult.Completed>>> invalidCombinations() {
        return Stream.of(
                Named.of("EXTRACTED sin extracción", () -> new PipelineResult.Completed(PipelineOutcome.EXTRACTED,
                        DocumentStatus.VALID, DOCUMENT, Optional.of(INVOICE), Optional.empty(), Optional.of(VALID),
                        LlmUsage.none())),
                Named.of("UNSUPPORTED con estado VALID", () -> new PipelineResult.Completed(
                        PipelineOutcome.UNSUPPORTED, DocumentStatus.VALID, DOCUMENT, Optional.of(UNSUPPORTED),
                        Optional.empty(), Optional.empty(), LlmUsage.none())),
                Named.of("NO_TEXT con clasificación [INVOICE]", () -> new PipelineResult.Completed(
                        PipelineOutcome.NO_TEXT, DocumentStatus.NEEDS_REVIEW, DOCUMENT, Optional.of(INVOICE),
                        Optional.empty(), Optional.empty(), LlmUsage.none())),
                Named.of("EXTRACTED VALID con validación NEEDS_REVIEW", () -> new PipelineResult.Completed(
                        PipelineOutcome.EXTRACTED, DocumentStatus.VALID, DOCUMENT, Optional.of(INVOICE),
                        Optional.of(extraction(DocumentType.INVOICE)), Optional.of(NEEDS_REVIEW), LlmUsage.none())),
                Named.of("EXTRACTED [INVOICE] con extracción de albarán", () -> new PipelineResult.Completed(
                        PipelineOutcome.EXTRACTED, DocumentStatus.VALID, DOCUMENT, Optional.of(INVOICE),
                        Optional.of(extraction(DocumentType.DELIVERY_NOTE)), Optional.of(VALID), LlmUsage.none())),
                Named.of("EXTRACTED con clasificación [UNSUPPORTED]", () -> new PipelineResult.Completed(
                        PipelineOutcome.EXTRACTED, DocumentStatus.VALID, DOCUMENT, Optional.of(UNSUPPORTED),
                        Optional.of(extraction(DocumentType.INVOICE)), Optional.of(VALID), LlmUsage.none())),
                Named.of("AMBIGUOUS con un solo candidato", () -> new PipelineResult.Completed(
                        PipelineOutcome.AMBIGUOUS, DocumentStatus.NEEDS_REVIEW, DOCUMENT, Optional.of(INVOICE),
                        Optional.empty(), Optional.empty(), LlmUsage.none())),
                Named.of("NO_TEXT con llamadas", () -> new PipelineResult.Completed(PipelineOutcome.NO_TEXT,
                        DocumentStatus.NEEDS_REVIEW, DOCUMENT, Optional.empty(), Optional.empty(), Optional.empty(),
                        new LlmUsage(List.of(new LlmCall(PipelineStage.CLASSIFICATION,
                                PipelineFixtures.CLASSIFICATION_METADATA))))));
    }

    // Spec: document-pipeline / Requirement: Invariantes del resultado completado / Scenario: Combinaciones no válidas
    @ParameterizedTest
    @MethodSource("invalidCombinations")
    void combinacionesNoValidas(Supplier<PipelineResult.Completed> construction) {
        assertThatThrownBy(construction::get).isInstanceOf(IllegalArgumentException.class);
    }

    // Spec: document-pipeline / Requirement: Invariantes del resultado completado
    @Test
    void combinacionesValidas() {
        assertThat(new PipelineResult.Completed(PipelineOutcome.EXTRACTED, DocumentStatus.NEEDS_REVIEW, DOCUMENT,
                Optional.of(INVOICE), Optional.of(extraction(DocumentType.INVOICE)), Optional.of(NEEDS_REVIEW),
                LlmUsage.none()).status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(new PipelineResult.Completed(PipelineOutcome.NO_TEXT, DocumentStatus.NEEDS_REVIEW, DOCUMENT,
                Optional.empty(), Optional.empty(), Optional.empty(), LlmUsage.none()).outcome())
                .isEqualTo(PipelineOutcome.NO_TEXT);
    }

    // Spec: document-pipeline / Requirement: Metadatos acumulados / Scenario: Clasificación y extracción sumadas
    @Test
    void totalesDeClasificacionYExtraccion() {
        LlmUsage usage = new LlmUsage(List.of(
                new LlmCall(PipelineStage.CLASSIFICATION, PipelineFixtures.CLASSIFICATION_METADATA),
                new LlmCall(PipelineStage.EXTRACTION, PipelineFixtures.EXTRACTION_METADATA)));

        assertThat(usage.totalInputTokens()).isEqualTo(2200);
        assertThat(usage.totalOutputTokens()).isEqualTo(400);
        assertThat(usage.totalLatencyMillis()).isEqualTo(3100);
        assertThat(usage.totalEstimatedCostUsd()).isEqualByComparingTo("0.011925");
    }

    // Spec: document-pipeline / Requirement: Metadatos acumulados / Scenario: Una llamada sin precio
    @Test
    void totalesConUnaLlamadaSinPrecio() {
        ExtractionMetadata unpriced = new ExtractionMetadata("anthropic", "claude-haiku-5-5", "classification/v1",
                1000, 50, 800, null);
        LlmUsage usage = new LlmUsage(List.of(new LlmCall(PipelineStage.CLASSIFICATION, unpriced),
                new LlmCall(PipelineStage.EXTRACTION, PipelineFixtures.EXTRACTION_METADATA)));

        assertThat(usage.totalEstimatedCostUsd()).isNull();
        assertThat(usage.totalInputTokens()).isEqualTo(2200);
        assertThat(usage.totalOutputTokens()).isEqualTo(400);
    }

    // Spec: document-pipeline / Requirement: Metadatos acumulados / Scenario: Llamadas sin metadatos
    @Test
    void totalesSinLlamadas() {
        assertThat(LlmUsage.none().totalEstimatedCostUsd()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(LlmUsage.none().totalInputTokens()).isZero();
        assertThat(LlmUsage.none().totalLatencyMillis()).isZero();
    }
}
