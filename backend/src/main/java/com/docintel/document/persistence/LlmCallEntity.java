package com.docintel.document.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** Fila de {@code llm_call}: una llamada al LLM de un documento, con su posición (desde 0) y sus metadatos. */
@Entity
@Table(name = "llm_call")
class LlmCallEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Column(name = "position", nullable = false)
    private short position;

    @Column(name = "stage", nullable = false, length = 20)
    private String stage;

    @Column(name = "provider", nullable = false)
    private String provider;

    @Column(name = "model", nullable = false)
    private String model;

    @Column(name = "prompt_version", nullable = false)
    private String promptVersion;

    @Column(name = "input_tokens", nullable = false)
    private long inputTokens;

    @Column(name = "output_tokens", nullable = false)
    private long outputTokens;

    @Column(name = "latency_millis", nullable = false)
    private long latencyMillis;

    /** Coste exacto, con su escala ({@code numeric} sin precisión); {@code null} si no se conoce. */
    @Column(name = "estimated_cost_usd")
    private BigDecimal estimatedCostUsd;

    protected LlmCallEntity() {}

    LlmCallEntity(UUID documentId, short position, String stage, String provider, String model,
            String promptVersion, long inputTokens, long outputTokens, long latencyMillis,
            BigDecimal estimatedCostUsd) {
        this.documentId = documentId;
        this.position = position;
        this.stage = stage;
        this.provider = provider;
        this.model = model;
        this.promptVersion = promptVersion;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.latencyMillis = latencyMillis;
        this.estimatedCostUsd = estimatedCostUsd;
    }

    short position() {
        return position;
    }

    String stage() {
        return stage;
    }

    String provider() {
        return provider;
    }

    String model() {
        return model;
    }

    String promptVersion() {
        return promptVersion;
    }

    long inputTokens() {
        return inputTokens;
    }

    long outputTokens() {
        return outputTokens;
    }

    long latencyMillis() {
        return latencyMillis;
    }

    BigDecimal estimatedCostUsd() {
        return estimatedCostUsd;
    }
}
