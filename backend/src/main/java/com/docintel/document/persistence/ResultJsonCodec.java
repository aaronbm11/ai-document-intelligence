package com.docintel.document.persistence;

import com.docintel.document.DocumentStatus;
import com.docintel.document.LlmCall;
import com.docintel.document.LlmUsage;
import com.docintel.document.PipelineOutcome;
import com.docintel.document.PipelineResult;
import com.docintel.document.PipelineStage;
import com.docintel.extraction.ClassificationResult;
import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.FormatIssue;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.processing.ProcessedDocument;
import com.docintel.processing.ProcessedPage;
import com.docintel.processing.ProcessingMetadata;
import com.docintel.processing.ProcessingWarning;
import com.docintel.processing.TextSource;
import com.docintel.processing.WarningCode;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import com.docintel.validation.Severity;
import com.docintel.validation.ValidationDecision;
import com.docintel.validation.ValidationReport;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Convierte un {@link PipelineResult.Completed} al JSON de la columna {@code document.result} (formato v1 de
 * {@link StoredResultV1}) y al revés. Usa un {@link JsonMapper} de Jackson 3 propio, no el bean de Spring, para que
 * cambiar la configuración JSON de la API no cambie lo que se guarda. La configuración es estricta y explícita:
 *
 * <ul>
 *   <li>una propiedad desconocida, una propiedad obligatoria ausente o un primitivo nulo hacen fallar la lectura;
 *   <li>las claves con {@code null} se escriben siempre.
 * </ul>
 *
 * <p>Al leer se reconstruyen los records del dominio, que vuelven a comprobar sus invariantes. Cualquier fallo de
 * lectura, también una versión de formato distinta de {@link #FORMAT_VERSION}, se lanza como
 * {@link IllegalStateException}. No depende de {@code document.api} ni de Jackson 2.
 */
final class ResultJsonCodec {

    /** Única versión del formato que este codec sabe escribir y leer. */
    static final short FORMAT_VERSION = 1;

    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(SerializationFeature.INDENT_OUTPUT)
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .build();

    /** JSON del resultado en el formato v1. */
    String write(PipelineResult.Completed result) {
        ProcessedDocument processing = result.processing();
        StoredResultV1 stored = new StoredResultV1(
                new StoredResultV1.Processing(
                        processing.metadata().duration().toNanos(),
                        processing.metadata().ocrPages(),
                        processing.pages().stream().map(page -> new StoredResultV1.Page(
                                page.number(), page.source().name(), page.ocrDpi(), page.text())).toList(),
                        processing.warnings().stream().map(warning -> new StoredResultV1.Warning(
                                warning.code().name(), warning.page(), warning.message(), warning.args())).toList()),
                result.classification().map(classification -> new StoredResultV1.Classification(
                        classification.candidates().stream().map(Enum::name).toList(), classification.reason()))
                        .orElse(null),
                result.extraction().map(ResultJsonCodec::extraction).orElse(null),
                result.validation().map(report -> new StoredResultV1.Validation(report.decision().name(),
                        report.findings().stream().map(finding -> new StoredResultV1.Finding(finding.code().name(),
                                finding.severity().name(), finding.path(), finding.args())).toList()))
                        .orElse(null));
        return mapper.writeValueAsString(stored);
    }

    /**
     * Reconstruye el resultado a partir de las columnas de {@code document}, el JSON y las llamadas de
     * {@code llm_call}. Los metadatos de la extracción son los de la llamada {@code EXTRACTION}, si la hay.
     *
     * @throws IllegalStateException si la versión no es {@link #FORMAT_VERSION}, el JSON no cumple el formato v1 o el
     *     resultado no cumple los invariantes del dominio
     */
    PipelineResult.Completed read(int formatVersion, String json, String fileName, long sizeBytes, int pageCount,
            String outcome, String status, LlmUsage usage) {
        if (formatVersion != FORMAT_VERSION) {
            throw new IllegalStateException("versión de formato del resultado desconocida: " + formatVersion);
        }
        try {
            StoredResultV1 stored = mapper.readValue(json, StoredResultV1.class);
            requireNonNull(stored.processing(), "processing");
            Optional<ExtractionMetadata> extractionMetadata = usage.calls().stream()
                    .filter(call -> call.stage() == PipelineStage.EXTRACTION)
                    .map(LlmCall::metadata)
                    .findFirst();
            return new PipelineResult.Completed(
                    PipelineOutcome.valueOf(outcome),
                    DocumentStatus.valueOf(status),
                    processing(stored.processing(), fileName, sizeBytes, pageCount),
                    Optional.ofNullable(stored.classification()).map(ResultJsonCodec::classification),
                    Optional.ofNullable(stored.extraction()).map(extraction -> extraction(extraction,
                            extractionMetadata)),
                    Optional.ofNullable(stored.validation()).map(ResultJsonCodec::validation),
                    usage);
        } catch (JacksonException | IllegalArgumentException | DateTimeException | NullPointerException e) {
            throw new IllegalStateException("el resultado guardado no cumple el formato v1: "
                    + e.getClass().getSimpleName(), e);
        }
    }

    // --- Escritura ---

    private static StoredResultV1.Extraction extraction(ExtractionResult extraction) {
        Object fields = switch (extraction) {
            case InvoiceExtraction invoice -> invoiceFields(invoice);
            case DeliveryNoteExtraction note -> deliveryNoteFields(note);
        };
        return new StoredResultV1.Extraction(extraction.type().name(), fields, extraction.formatIssues().stream()
                .map(issue -> new StoredResultV1.FormatIssue(issue.path(), issue.rawValue(), issue.page(),
                        issue.quote()))
                .toList());
    }

    private static StoredResultV1.InvoiceFields invoiceFields(InvoiceExtraction invoice) {
        return new StoredResultV1.InvoiceFields(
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
                invoice.lines().stream().map(line -> new StoredResultV1.InvoiceLine(text(line.description()),
                        decimal(line.quantity()), decimal(line.unitPrice()), decimal(line.amount()))).toList(),
                invoice.taxBreakdown().stream().map(tax -> new StoredResultV1.TaxEntry(decimal(tax.base()),
                        decimal(tax.rate()), decimal(tax.amount()))).toList(),
                new StoredResultV1.TaxEntry(decimal(invoice.withholding().base()),
                        decimal(invoice.withholding().rate()), decimal(invoice.withholding().amount())));
    }

    private static StoredResultV1.InvoiceParty invoiceParty(InvoiceExtraction.Party party) {
        return new StoredResultV1.InvoiceParty(text(party.name()), text(party.taxId()), text(party.address()));
    }

    private static StoredResultV1.DeliveryNoteFields deliveryNoteFields(DeliveryNoteExtraction note) {
        return new StoredResultV1.DeliveryNoteFields(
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
                new StoredResultV1.DeliveryNoteParty(text(note.supplier().name()), text(note.supplier().taxId())),
                new StoredResultV1.DeliveryNoteParty(text(note.customer().name()), text(note.customer().taxId())),
                note.lines().stream().map(line -> new StoredResultV1.DeliveryNoteLine(text(line.articleCode()),
                        text(line.description()), decimal(line.quantity()), text(line.unit()),
                        decimal(line.unitPrice()), decimal(line.amount()))).toList());
    }

    private static StoredResultV1.Field<String> text(ExtractedField<String> field) {
        return field(field, Function.identity());
    }

    private static StoredResultV1.Field<String> decimal(ExtractedField<BigDecimal> field) {
        return field(field, BigDecimal::toPlainString);
    }

    private static StoredResultV1.Field<String> date(ExtractedField<LocalDate> field) {
        return field(field, LocalDate::toString);
    }

    private static <T, R> StoredResultV1.Field<R> field(ExtractedField<T> field, Function<T, R> value) {
        return new StoredResultV1.Field<>(
                field.value() == null ? null : value.apply(field.value()), field.page(), field.quote());
    }

    // --- Lectura ---

    private static ProcessedDocument processing(StoredResultV1.Processing stored, String fileName, long sizeBytes,
            int pageCount) {
        List<ProcessedPage> pages = requireNonNull(stored.pages(), "pages").stream()
                .map(page -> new ProcessedPage(page.number(), page.text(), TextSource.valueOf(page.source()),
                        page.ocrDpi()))
                .toList();
        List<ProcessingWarning> warnings = requireNonNull(stored.warnings(), "warnings").stream()
                .map(warning -> new ProcessingWarning(WarningCode.valueOf(warning.code()), warning.page(),
                        warning.message(), warning.args()))
                .toList();
        return new ProcessedDocument(pages, warnings, new ProcessingMetadata(fileName, sizeBytes, pageCount,
                requireNonNull(stored.ocrPages(), "ocrPages"), Duration.ofNanos(stored.durationNanos())));
    }

    private static ClassificationResult classification(StoredResultV1.Classification stored) {
        return new ClassificationResult(requireNonNull(stored.candidates(), "candidates").stream()
                .map(DocumentType::fromText).toList(), stored.reason());
    }

    private ExtractionResult extraction(StoredResultV1.Extraction stored, Optional<ExtractionMetadata> metadata) {
        List<FormatIssue> issues = requireNonNull(stored.formatIssues(), "formatIssues").stream()
                .map(issue -> new FormatIssue(issue.path(), issue.rawValue(), issue.page(), issue.quote()))
                .toList();
        Object fields = requireNonNull(stored.fields(), "fields");
        return switch (DocumentType.fromText(requireNonNull(stored.type(), "type"))) {
            case INVOICE -> invoice(mapper.convertValue(fields, StoredResultV1.InvoiceFields.class), issues,
                    metadata);
            case DELIVERY_NOTE -> deliveryNote(mapper.convertValue(fields, StoredResultV1.DeliveryNoteFields.class),
                    issues, metadata);
            case UNSUPPORTED -> throw new IllegalArgumentException("una extracción no puede ser UNSUPPORTED");
        };
    }

    private static InvoiceExtraction invoice(StoredResultV1.InvoiceFields fields, List<FormatIssue> issues,
            Optional<ExtractionMetadata> metadata) {
        StoredResultV1.TaxEntry withholding = requireNonNull(fields.withholding(), "withholding");
        return new InvoiceExtraction(
                text(fields.number()),
                text(fields.series()),
                date(fields.issueDate()),
                date(fields.dueDate()),
                decimal(fields.taxableBase()),
                decimal(fields.total()),
                text(fields.currency()),
                text(fields.paymentMethod()),
                invoiceParty(fields.issuer()),
                invoiceParty(fields.recipient()),
                requireNonNull(fields.lines(), "lines").stream().map(line -> new InvoiceExtraction.Line(
                        text(line.description()), decimal(line.quantity()), decimal(line.unitPrice()),
                        decimal(line.amount()))).toList(),
                requireNonNull(fields.taxBreakdown(), "taxBreakdown").stream().map(tax -> new InvoiceExtraction.TaxEntry(
                        decimal(tax.base()), decimal(tax.rate()), decimal(tax.amount()))).toList(),
                new InvoiceExtraction.Withholding(decimal(withholding.base()), decimal(withholding.rate()),
                        decimal(withholding.amount())),
                issues,
                metadata);
    }

    private static InvoiceExtraction.Party invoiceParty(StoredResultV1.InvoiceParty party) {
        requireNonNull(party, "party");
        return new InvoiceExtraction.Party(text(party.name()), text(party.taxId()), text(party.address()));
    }

    private static DeliveryNoteExtraction deliveryNote(StoredResultV1.DeliveryNoteFields fields,
            List<FormatIssue> issues, Optional<ExtractionMetadata> metadata) {
        return new DeliveryNoteExtraction(
                text(fields.number()),
                date(fields.date()),
                text(fields.deliveryAddress()),
                text(fields.orderReference()),
                text(fields.relatedInvoiceNumber()),
                text(fields.carrier()),
                leaf(fields.packageCount(), Function.identity()),
                decimal(fields.totalWeight()),
                text(fields.weightUnit()),
                leaf(fields.receiptSignaturePresent(), Function.identity()),
                decimal(fields.total()),
                text(fields.currency()),
                deliveryNoteParty(fields.supplier()),
                deliveryNoteParty(fields.customer()),
                requireNonNull(fields.lines(), "lines").stream().map(line -> new DeliveryNoteExtraction.Line(
                        text(line.articleCode()), text(line.description()), decimal(line.quantity()),
                        text(line.unit()), decimal(line.unitPrice()), decimal(line.amount()))).toList(),
                issues,
                metadata);
    }

    private static DeliveryNoteExtraction.Party deliveryNoteParty(StoredResultV1.DeliveryNoteParty party) {
        requireNonNull(party, "party");
        return new DeliveryNoteExtraction.Party(text(party.name()), text(party.taxId()));
    }

    private static ValidationReport validation(StoredResultV1.Validation stored) {
        return new ValidationReport(ValidationDecision.valueOf(stored.decision()),
                requireNonNull(stored.findings(), "findings").stream()
                        .map(finding -> new Finding(FindingCode.valueOf(finding.code()),
                                Severity.valueOf(finding.severity()), finding.path(), finding.args()))
                        .toList());
    }

    private static ExtractedField<String> text(StoredResultV1.Field<String> field) {
        return leaf(field, Function.identity());
    }

    private static ExtractedField<BigDecimal> decimal(StoredResultV1.Field<String> field) {
        return leaf(field, BigDecimal::new);
    }

    private static ExtractedField<LocalDate> date(StoredResultV1.Field<String> field) {
        return leaf(field, LocalDate::parse);
    }

    private static <T, R> ExtractedField<R> leaf(StoredResultV1.Field<T> field, Function<T, R> value) {
        requireNonNull(field, "field");
        return new ExtractedField<>(field.value() == null ? null : value.apply(field.value()), field.page(),
                field.quote());
    }

    private static <T> T requireNonNull(T value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " no puede ser nulo en el formato v1");
        }
        return value;
    }
}
