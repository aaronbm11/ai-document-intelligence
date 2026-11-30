package com.docintel.validation.internal;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * El albarán debe tener al menos una línea ({@code SIN_LINEAS}) y cada cantidad con valor debe ser mayor que 0
 * ({@code CANTIDAD_NO_POSITIVA}). La cantidad ausente la señala la regla de obligatorios.
 */
public final class DeliveryNoteLinesRule implements ValidationRule<DeliveryNoteExtraction> {

    @Override
    public List<Finding> apply(DeliveryNoteExtraction note, Map<Integer, String> pageTexts, Set<String> flaggedPaths) {
        if (note.lines().isEmpty()) {
            return List.of(Finding.of(FindingCode.SIN_LINEAS, "lines", "El albarán no tiene ninguna línea"));
        }
        List<Finding> findings = new ArrayList<>();
        for (int i = 0; i < note.lines().size(); i++) {
            BigDecimal quantity = note.lines().get(i).quantity().value();
            if (quantity != null && quantity.signum() <= 0) {
                findings.add(Finding.of(FindingCode.CANTIDAD_NO_POSITIVA, "lines[" + i + "].quantity",
                        "La cantidad debe ser mayor que 0: " + quantity.toPlainString()));
            }
        }
        return findings;
    }
}
