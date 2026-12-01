package com.docintel.document;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Uso del LLM en un documento: las llamadas con metadatos, en orden, y sus totales.
 *
 * @param calls llamadas, en orden; lista no nula sin nulos
 */
public record LlmUsage(List<LlmCall> calls) {

    public LlmUsage {
        if (calls == null || calls.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("calls no puede ser nula ni contener nulos");
        }
        calls = List.copyOf(calls);
    }

    /** Uso sin llamadas. */
    public static LlmUsage none() {
        return new LlmUsage(List.of());
    }

    public long totalInputTokens() {
        return calls.stream().mapToLong(call -> call.metadata().inputTokens()).sum();
    }

    public long totalOutputTokens() {
        return calls.stream().mapToLong(call -> call.metadata().outputTokens()).sum();
    }

    public long totalLatencyMillis() {
        return calls.stream().mapToLong(call -> call.metadata().latencyMillis()).sum();
    }

    /** Suma de los costes; {@code null} si alguna llamada no tiene coste y {@code 0} si no hay llamadas. */
    public BigDecimal totalEstimatedCostUsd() {
        BigDecimal total = BigDecimal.ZERO;
        for (LlmCall call : calls) {
            BigDecimal cost = call.metadata().estimatedCostUsd();
            if (cost == null) {
                return null;
            }
            total = total.add(cost);
        }
        return total;
    }
}
