package com.docintel.extraction;

import static java.util.Objects.requireNonNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Resultado normalizado de la extracción de una factura. Cualquier campo puede estar ausente y las listas, vacías. */
public record InvoiceExtraction(
        ExtractedField<String> number,
        ExtractedField<String> series,
        ExtractedField<LocalDate> issueDate,
        ExtractedField<LocalDate> dueDate,
        ExtractedField<BigDecimal> taxableBase,
        ExtractedField<BigDecimal> total,
        ExtractedField<String> currency,
        ExtractedField<String> paymentMethod,
        Party issuer,
        Party recipient,
        List<Line> lines,
        List<TaxEntry> taxBreakdown,
        Withholding withholding,
        List<FormatIssue> formatIssues,
        Optional<ExtractionMetadata> metadata) implements ExtractionResult {

    public InvoiceExtraction {
        requireNonNull(number, "number");
        requireNonNull(series, "series");
        requireNonNull(issueDate, "issueDate");
        requireNonNull(dueDate, "dueDate");
        requireNonNull(taxableBase, "taxableBase");
        requireNonNull(total, "total");
        requireNonNull(currency, "currency");
        requireNonNull(paymentMethod, "paymentMethod");
        requireNonNull(issuer, "issuer");
        requireNonNull(recipient, "recipient");
        requireNonNull(withholding, "withholding");
        requireNonNull(metadata, "metadata");
        lines = List.copyOf(lines);
        taxBreakdown = List.copyOf(taxBreakdown);
        formatIssues = List.copyOf(formatIssues);
    }

    @Override
    public DocumentType type() {
        return DocumentType.INVOICE;
    }

    @Override
    public InvoiceExtraction withMetadata(ExtractionMetadata newMetadata) {
        return new InvoiceExtraction(number, series, issueDate, dueDate, taxableBase, total, currency,
                paymentMethod, issuer, recipient, lines, taxBreakdown, withholding, formatIssues,
                Optional.of(newMetadata));
    }

    /** Emisor o receptor de la factura. */
    public record Party(ExtractedField<String> name, ExtractedField<String> taxId, ExtractedField<String> address) {
        public Party {
            requireNonNull(name, "name");
            requireNonNull(taxId, "taxId");
            requireNonNull(address, "address");
        }
    }

    /** Línea de la factura, en el orden del documento. */
    public record Line(
            ExtractedField<String> description,
            ExtractedField<BigDecimal> quantity,
            ExtractedField<BigDecimal> unitPrice,
            ExtractedField<BigDecimal> amount) {
        public Line {
            requireNonNull(description, "description");
            requireNonNull(quantity, "quantity");
            requireNonNull(unitPrice, "unitPrice");
            requireNonNull(amount, "amount");
        }
    }

    /** Entrada del desglose de IVA; {@code rate} en tanto por ciento. */
    public record TaxEntry(
            ExtractedField<BigDecimal> base, ExtractedField<BigDecimal> rate, ExtractedField<BigDecimal> amount) {
        public TaxEntry {
            requireNonNull(base, "base");
            requireNonNull(rate, "rate");
            requireNonNull(amount, "amount");
        }
    }

    /** Retención de IRPF; {@code rate} en tanto por ciento. */
    public record Withholding(
            ExtractedField<BigDecimal> base, ExtractedField<BigDecimal> rate, ExtractedField<BigDecimal> amount) {
        public Withholding {
            requireNonNull(base, "base");
            requireNonNull(rate, "rate");
            requireNonNull(amount, "amount");
        }
    }
}
