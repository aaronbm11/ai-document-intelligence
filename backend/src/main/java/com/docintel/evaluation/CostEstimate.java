package com.docintel.evaluation;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.TokenPrice;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;

/**
 * Estimaciones de coste de la evaluación (decisión 7 del diseño), en {@link BigDecimal} y con precios en USD por
 * millón de tokens. {@code c} son los caracteres del texto del documento y {@code L} sus líneas en la etiqueta.
 *
 * <ul>
 *   <li><b>Esperado de referencia</b> (para el plan): clasificación con entrada {@code 1000 + ⌈min(c, 8000)/3⌉} y salida
 *       {@code 100}; si no es {@code UNSUPPORTED}, extracción con entrada {@code 2200 + ⌈c/3⌉} y salida
 *       {@code 900 + 100 × L}.
 *   <li><b>Peor caso</b> (para el tope): {@code (4000 + ⌈c/2⌉) × entrada / 10⁶ + maxTokens × salida / 10⁶} para la
 *       clasificación y para la extracción, sea cual sea el tipo esperado.
 * </ul>
 */
public final class CostEstimate {

    private static final MathContext DIVISION = MathContext.DECIMAL128;

    private CostEstimate() {}

    /** Esperado de referencia de un documento con un modelo, sin redondeo. */
    public static BigDecimal expectedReference(DocumentType expectedType, long chars, int lines, TokenPrice model,
            TokenPrice classifier) {
        Objects.requireNonNull(expectedType, "expectedType");
        BigDecimal cost = cost(1000 + ceilDiv(Math.min(chars, 8000), 3), 100, classifier);
        if (expectedType != DocumentType.UNSUPPORTED) {
            cost = cost.add(cost(2200 + ceilDiv(chars, 3), 900 + 100L * lines, model));
        }
        return cost;
    }

    /**
     * Esperado calibrado: el de referencia de los pendientes multiplicado por el coste real de los intentos terminados
     * dividido entre su coste de referencia. Sin referencia de los terminados, el de referencia.
     */
    public static BigDecimal calibrated(BigDecimal pendingReference, BigDecimal actualDone, BigDecimal referenceDone) {
        if (referenceDone == null || referenceDone.signum() == 0 || actualDone == null) {
            return pendingReference;
        }
        return pendingReference.multiply(actualDone).divide(referenceDone, DIVISION);
    }

    /** Peor caso de un documento con un modelo, separado en la parte de clasificación y la de extracción. */
    public static WorstCase worstCase(long chars, TokenPrice model, TokenPrice classifier, int maxTokens) {
        long input = 4000 + ceilDiv(chars, 2);
        return new WorstCase(cost(input, maxTokens, classifier), cost(input, maxTokens, model));
    }

    /** Si el par cabe en el tope: {@code gastado + peor caso ≤ tope}. */
    public static boolean withinCap(BigDecimal spent, BigDecimal worstCase, BigDecimal cap) {
        return spent.add(worstCase).compareTo(cap) <= 0;
    }

    private static BigDecimal cost(long input, long output, TokenPrice price) {
        return BigDecimal.valueOf(input).multiply(price.inputPerMtok())
                .add(BigDecimal.valueOf(output).multiply(price.outputPerMtok()))
                .movePointLeft(6);
    }

    private static long ceilDiv(long value, long divisor) {
        return Math.ceilDiv(value, divisor);
    }
}
