package com.docintel.evaluation;

import com.docintel.document.DocumentStatus;
import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineStage;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractionResult;
import com.docintel.processing.TextSource;
import com.docintel.validation.ValidationDecision;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Constructor de intentos para los tests de la evaluación: parte de un intento definitivo completado y vacío. */
final class TestAttempts {

    static final Instant AT = Instant.parse("2026-12-10T09:00:00Z");

    private String docId;
    private String model;
    private Phase phase = Phase.PILOT;
    private boolean isFinal = true;
    private Attempt.Kind kind = Attempt.Kind.COMPLETED;
    private PipelineOutcome outcome = PipelineOutcome.EXTRACTED;
    private DocumentStatus status = DocumentStatus.VALID;
    private PipelineStage failureStage;
    private ExtractionFailureReason failureReason;
    private List<DocumentType> classification = List.of();
    private DocumentType extractionType;
    private ExtractionResult extraction;
    private ValidationDecision validation;
    private List<ExpectedFinding> findings = List.of();
    private final List<Attempt.CallInfo> calls = new ArrayList<>();
    private BigDecimal imputed = BigDecimal.ZERO;

    private TestAttempts(String docId, String model) {
        this.docId = docId;
        this.model = model;
    }

    static TestAttempts of(String docId, String model) {
        return new TestAttempts(docId, model);
    }

    /** Completado con extracción: clasificación de un candidato, resultado EXTRACTED y la validación dada. */
    TestAttempts extracted(ExtractionResult value, ValidationDecision decision, ExpectedFinding... found) {
        kind = Attempt.Kind.COMPLETED;
        outcome = PipelineOutcome.EXTRACTED;
        status = decision == ValidationDecision.VALID ? DocumentStatus.VALID : DocumentStatus.NEEDS_REVIEW;
        classification = List.of(value.type());
        extractionType = value.type();
        extraction = value;
        validation = decision;
        findings = List.of(found);
        return this;
    }

    TestAttempts completed(PipelineOutcome value, DocumentStatus valueStatus, DocumentType... candidates) {
        kind = Attempt.Kind.COMPLETED;
        outcome = value;
        status = valueStatus;
        classification = List.of(candidates);
        return this;
    }

    TestAttempts failed(PipelineStage stage, ExtractionFailureReason reason) {
        kind = Attempt.Kind.FAILED;
        outcome = null;
        status = null;
        failureStage = stage;
        failureReason = reason;
        isFinal = Attempt.MODEL_FAILURES.contains(reason);
        return this;
    }

    TestAttempts extractionType(DocumentType value) {
        extractionType = value;
        return this;
    }

    TestAttempts notFinal() {
        isFinal = false;
        return this;
    }

    TestAttempts phase(Phase value) {
        phase = value;
        return this;
    }

    TestAttempts call(PipelineStage stage, String callModel, long in, long out, long latency, String cost) {
        calls.add(new Attempt.CallInfo(stage, "anthropic", callModel, "invoice/v1", in, out, latency,
                cost == null ? null : new BigDecimal(cost)));
        return this;
    }

    TestAttempts cost(String value) {
        return call(PipelineStage.EXTRACTION, model, 0, 0, 1000, value);
    }

    TestAttempts imputed(String value) {
        imputed = new BigDecimal(value);
        return this;
    }

    Attempt build() {
        return new Attempt(docId, model, phase, isFinal, AT, kind, outcome, status, null, failureStage, failureReason,
                classification, classification.isEmpty() ? null : "Motivo de prueba", extractionType, extraction,
                validation, findings, List.of(new Attempt.PageInfo(1, TextSource.NATIVE, 500)), List.of(), calls,
                imputed);
    }
}
