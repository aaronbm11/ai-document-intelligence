package com.docintel.document.api;

import com.docintel.document.LlmUsage;
import com.docintel.document.PipelineResult;
import com.docintel.document.StoredDocument;
import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessingMetadata;
import com.docintel.review.Review;
import com.docintel.review.ReviewAction;
import com.docintel.validation.ValidationReport;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Mapeo explícito de un documento guardado ({@link StoredDocument}: su id y su {@link PipelineResult.Completed}) y de
 * su {@link Review} al JSON de la respuesta ({@link DocumentResponse}), sin
 * anotaciones de Jackson sobre el dominio. Los decimales del documento salen con {@link BigDecimal#toPlainString()},
 * conservando su escala; los costes, además, sin ceros finales; las fechas, en ISO 8601. El texto de las páginas no se
 * incluye. Los mensajes de los hallazgos y de los avisos se generan con {@link ApiMessages} en el idioma de la
 * respuesta, a partir de su código y sus argumentos.
 */
final class DocumentResponseMapper {

    private DocumentResponseMapper() {}

    static DocumentResponse toResponse(StoredDocument document, Review review, ApiMessages messages,
            Locale locale) {
        PipelineResult.Completed result = document.result();
        String documentType = switch (result.outcome()) {
            case EXTRACTED -> result.extraction().orElseThrow().type().name();
            case UNSUPPORTED -> DocumentType.UNSUPPORTED.name();
            case AMBIGUOUS, NO_TEXT -> null;
        };
        return new DocumentResponse(
                document.id().toString(),
                result.status().name(),
                result.outcome().name(),
                documentType,
                result.classification().map(DocumentResponseMapper::classification).orElse(null),
                result.extraction().map(DocumentResponseMapper::extraction).orElse(null),
                result.validation().map(report -> validation(report, messages, locale)).orElse(null),
                processing(result.processing(), messages, locale),
                llm(result.usage()),
                review(review, messages, locale));
    }

    private static DocumentResponse.Review review(Review review, ApiMessages messages, Locale locale) {
        return new DocumentResponse.Review(
                review.status().name(),
                review.version(),
                review.correctedPaths(),
                review.extraction().map(DocumentResponseMapper::extraction).orElse(null),
                review.validation().map(report -> validation(report, messages, locale)).orElse(null),
                review.history().stream().map(DocumentResponseMapper::reviewAction).toList());
    }

    private static DocumentResponse.ReviewAction reviewAction(ReviewAction action) {
        return new DocumentResponse.ReviewAction(action.version(), action.type().name(), action.reviewer(),
                action.reason(), action.createdAt().toString(), action.changes().stream()
                        .map(change -> new DocumentResponse.ReviewChange(change.op().name(), change.path(),
                                change.previousValue(), change.newValue(), change.removedEntry()))
                        .toList());
    }

    private static DocumentResponse.Classification classification(ClassificationResult classification) {
        return new DocumentResponse.Classification(
                classification.candidates().stream().map(Enum::name).toList(), classification.reason());
    }

    private static DocumentResponse.Extraction extraction(ExtractionResult extraction) {
        DocumentResponse.Fields fields = switch (extraction) {
            case InvoiceExtraction invoice -> invoiceFields(invoice);
            case DeliveryNoteExtraction note -> deliveryNoteFields(note);
        };
        List<DocumentResponse.FormatIssue> issues = extraction.formatIssues().stream()
                .map(issue -> new DocumentResponse.FormatIssue(
                        issue.path(), issue.rawValue(), issue.page(), issue.quote()))
                .toList();
        return new DocumentResponse.Extraction(extraction.type().name(), fields, issues);
    }

    private static DocumentResponse.InvoiceFields invoiceFields(InvoiceExtraction invoice) {
        return new DocumentResponse.InvoiceFields(
                text(invoice.number()),
                text(invoice.series()),
                date(invoice.issueDate()),
                date(invoice.dueDate()),
                decimal(invoice.taxableBase()),
                decimal(invoice.total()),
                text(invoice.currency()),
                text(invoice.paymentMethod()),
                invoiceParty(invoice.issuer()),
                invoiceParty(invoice.recipient()),
                invoice.lines().stream().map(line -> new DocumentResponse.InvoiceLine(
                        text(line.description()), decimal(line.quantity()), decimal(line.unitPrice()),
                        decimal(line.amount()))).toList(),
                invoice.taxBreakdown().stream().map(tax -> new DocumentResponse.TaxEntry(
                        decimal(tax.base()), decimal(tax.rate()), decimal(tax.amount()))).toList(),
                new DocumentResponse.TaxEntry(decimal(invoice.withholding().base()),
                        decimal(invoice.withholding().rate()), decimal(invoice.withholding().amount())));
    }

    private static DocumentResponse.InvoiceParty invoiceParty(InvoiceExtraction.Party party) {
        return new DocumentResponse.InvoiceParty(text(party.name()), text(party.taxId()), text(party.address()));
    }

    private static DocumentResponse.DeliveryNoteFields deliveryNoteFields(DeliveryNoteExtraction note) {
        return new DocumentResponse.DeliveryNoteFields(
                text(note.number()),
                date(note.date()),
                text(note.deliveryAddress()),
                text(note.orderReference()),
                text(note.relatedInvoiceNumber()),
                text(note.carrier()),
                field(note.packageCount(), Function.identity()),
                decimal(note.totalWeight()),
                text(note.weightUnit()),
                field(note.receiptSignaturePresent(), Function.identity()),
                decimal(note.total()),
                text(note.currency()),
                deliveryNoteParty(note.supplier()),
                deliveryNoteParty(note.customer()),
                note.lines().stream().map(line -> new DocumentResponse.DeliveryNoteLine(
                        text(line.articleCode()), text(line.description()), decimal(line.quantity()),
                        text(line.unit()), decimal(line.unitPrice()), decimal(line.amount()))).toList());
    }

    private static DocumentResponse.DeliveryNoteParty deliveryNoteParty(DeliveryNoteExtraction.Party party) {
        return new DocumentResponse.DeliveryNoteParty(text(party.name()), text(party.taxId()));
    }

    private static DocumentResponse.Field<String> text(ExtractedField<String> field) {
        return field(field, Function.identity());
    }

    private static DocumentResponse.Field<String> decimal(ExtractedField<BigDecimal> field) {
        return field(field, BigDecimal::toPlainString);
    }

    private static DocumentResponse.Field<String> date(ExtractedField<LocalDate> field) {
        return field(field, LocalDate::toString);
    }

    private static <T, R> DocumentResponse.Field<R> field(ExtractedField<T> field, Function<T, R> value) {
        return new DocumentResponse.Field<>(
                field.value() == null ? null : value.apply(field.value()), field.page(), field.quote());
    }

    private static DocumentResponse.Validation validation(ValidationReport report, ApiMessages messages,
            Locale locale) {
        return new DocumentResponse.Validation(report.decision().name(), report.findings().stream()
                .map(finding -> new DocumentResponse.Finding(finding.code().name(), finding.severity().name(),
                        finding.path(), messages.finding(finding, locale)))
                .toList());
    }

    private static DocumentResponse.Processing processing(ProcessedDocument document, ApiMessages messages,
            Locale locale) {
        ProcessingMetadata metadata = document.metadata();
        return new DocumentResponse.Processing(
                metadata.fileName(),
                metadata.sizeBytes(),
                metadata.pageCount(),
                metadata.ocrPages(),
                document.pages().stream()
                        .map(page -> new DocumentResponse.Page(page.number(), page.source().name(), page.ocrDpi()))
                        .toList(),
                document.warnings().stream()
                        .map(warning -> new DocumentResponse.Warning(
                                warning.code().name(), warning.page(), messages.warning(warning, locale)))
                        .toList(),
                metadata.duration().toMillis());
    }

    private static DocumentResponse.Llm llm(LlmUsage usage) {
        return new DocumentResponse.Llm(
                usage.calls().stream().map(call -> llmCall(call.stage().name(), call.metadata())).toList(),
                usage.totalInputTokens(),
                usage.totalOutputTokens(),
                usage.totalLatencyMillis(),
                cost(usage.totalEstimatedCostUsd()));
    }

    private static DocumentResponse.LlmCall llmCall(String stage, ExtractionMetadata metadata) {
        return new DocumentResponse.LlmCall(stage, metadata.provider(), metadata.model(), metadata.promptVersion(),
                metadata.inputTokens(), metadata.outputTokens(), metadata.latencyMillis(),
                cost(metadata.estimatedCostUsd()));
    }

    /** Coste sin ceros finales ni notación científica ({@code "0.0118"}, {@code "0"}); {@code null} si no se conoce. */
    static String cost(BigDecimal cost) {
        return cost == null ? null : cost.stripTrailingZeros().toPlainString();
    }
}
