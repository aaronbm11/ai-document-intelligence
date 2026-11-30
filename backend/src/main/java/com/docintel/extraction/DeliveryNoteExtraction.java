package com.docintel.extraction;

import static java.util.Objects.requireNonNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Resultado normalizado de la extracción de un albarán. Cualquier campo puede estar ausente y las listas, vacías. */
public record DeliveryNoteExtraction(
        ExtractedField<String> number,
        ExtractedField<LocalDate> date,
        ExtractedField<String> deliveryAddress,
        ExtractedField<String> orderReference,
        ExtractedField<String> relatedInvoiceNumber,
        ExtractedField<String> carrier,
        ExtractedField<Integer> packageCount,
        ExtractedField<BigDecimal> totalWeight,
        ExtractedField<String> weightUnit,
        ExtractedField<Boolean> receiptSignaturePresent,
        ExtractedField<BigDecimal> total,
        ExtractedField<String> currency,
        Party supplier,
        Party customer,
        List<Line> lines,
        List<FormatIssue> formatIssues,
        Optional<ExtractionMetadata> metadata) implements ExtractionResult {

    public DeliveryNoteExtraction {
        requireNonNull(number, "number");
        requireNonNull(date, "date");
        requireNonNull(deliveryAddress, "deliveryAddress");
        requireNonNull(orderReference, "orderReference");
        requireNonNull(relatedInvoiceNumber, "relatedInvoiceNumber");
        requireNonNull(carrier, "carrier");
        requireNonNull(packageCount, "packageCount");
        requireNonNull(totalWeight, "totalWeight");
        requireNonNull(weightUnit, "weightUnit");
        requireNonNull(receiptSignaturePresent, "receiptSignaturePresent");
        if (Boolean.FALSE.equals(receiptSignaturePresent.value())) {
            throw new IllegalArgumentException("receiptSignaturePresent solo admite true o ausente");
        }
        requireNonNull(total, "total");
        requireNonNull(currency, "currency");
        requireNonNull(supplier, "supplier");
        requireNonNull(customer, "customer");
        requireNonNull(metadata, "metadata");
        lines = List.copyOf(lines);
        formatIssues = List.copyOf(formatIssues);
    }

    @Override
    public DocumentType type() {
        return DocumentType.DELIVERY_NOTE;
    }

    /** Un albarán es valorado si al menos una línea tiene precio unitario o importe. */
    public boolean isValued() {
        return lines.stream().anyMatch(line -> line.unitPrice().isPresent() || line.amount().isPresent());
    }

    @Override
    public DeliveryNoteExtraction withMetadata(ExtractionMetadata newMetadata) {
        return new DeliveryNoteExtraction(number, date, deliveryAddress, orderReference, relatedInvoiceNumber,
                carrier, packageCount, totalWeight, weightUnit, receiptSignaturePresent, total, currency, supplier,
                customer, lines, formatIssues, Optional.of(newMetadata));
    }

    /** Proveedor o cliente del albarán. */
    public record Party(ExtractedField<String> name, ExtractedField<String> taxId) {
        public Party {
            requireNonNull(name, "name");
            requireNonNull(taxId, "taxId");
        }
    }

    /** Línea del albarán, en el orden del documento. */
    public record Line(
            ExtractedField<String> articleCode,
            ExtractedField<String> description,
            ExtractedField<BigDecimal> quantity,
            ExtractedField<String> unit,
            ExtractedField<BigDecimal> unitPrice,
            ExtractedField<BigDecimal> amount) {
        public Line {
            requireNonNull(articleCode, "articleCode");
            requireNonNull(description, "description");
            requireNonNull(quantity, "quantity");
            requireNonNull(unit, "unit");
            requireNonNull(unitPrice, "unitPrice");
            requireNonNull(amount, "amount");
        }
    }
}
