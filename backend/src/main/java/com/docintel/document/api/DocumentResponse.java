package com.docintel.document.api;

import java.util.List;
import java.util.Map;

/**
 * Cuerpo JSON de un documento: respuesta 201 o 200 de {@code POST /api/documents} y 200 de
 * {@code GET /api/documents/{id}} y de las rutas de revisión. DTOs inmutables separados del dominio; los construye
 * {@link DocumentResponseMapper}. Importes, cantidades, precios, porcentajes, pesos y costes van como cadena decimal;
 * las fechas, como cadena ISO 8601. Las claves con {@code null} se serializan siempre.
 *
 * @param id UUID del documento guardado
 * @param status {@code VALID}, {@code NEEDS_REVIEW} o {@code UNSUPPORTED}
 * @param outcome {@code EXTRACTED}, {@code UNSUPPORTED}, {@code AMBIGUOUS} o {@code NO_TEXT}
 * @param documentType tipo extraído, {@code UNSUPPORTED} o {@code null} (ambiguo o sin texto)
 * @param classification clasificación, o {@code null} sin texto
 * @param extraction extracción original, o {@code null} si no se extrajo
 * @param validation validación original, o {@code null} si no se extrajo
 * @param processing metadatos y avisos del procesado del PDF (sin el texto de las páginas)
 * @param llm llamadas al LLM y sus totales
 * @param review revisión, con los datos actuales
 */
public record DocumentResponse(
        String id,
        String status,
        String outcome,
        String documentType,
        Classification classification,
        Extraction extraction,
        Validation validation,
        Processing processing,
        Llm llm,
        Review review) {

    /**
     * Clasificación: candidatos y motivo. {@code reason} es texto generado por el modelo y se devuelve tal cual, sin
     * traducir, sea cual sea el idioma de la respuesta (suele estar en español porque el prompt está en español).
     */
    public record Classification(List<String> candidates, String reason) {}

    /** Campo extraído {@code { value, page, quote }}; ausente, los tres a {@code null}. */
    public record Field<T>(T value, Integer page, String quote) {}

    /** Extracción: tipo, campos del tipo e incidencias de formato. */
    public record Extraction(String type, Fields fields, List<FormatIssue> formatIssues) {}

    /** Campos de una factura o de un albarán. */
    public sealed interface Fields permits InvoiceFields, DeliveryNoteFields {}

    /** Campos de una factura, con los nombres de {@code InvoiceExtraction}. */
    public record InvoiceFields(
            Field<String> number,
            Field<String> series,
            Field<String> issueDate,
            Field<String> dueDate,
            Field<String> taxableBase,
            Field<String> total,
            Field<String> currency,
            Field<String> paymentMethod,
            InvoiceParty issuer,
            InvoiceParty recipient,
            List<InvoiceLine> lines,
            List<TaxEntry> taxBreakdown,
            TaxEntry withholding) implements Fields {}

    /** Emisor o receptor de una factura. */
    public record InvoiceParty(Field<String> name, Field<String> taxId, Field<String> address) {}

    /** Línea de una factura. */
    public record InvoiceLine(
            Field<String> description, Field<String> quantity, Field<String> unitPrice, Field<String> amount) {}

    /** Entrada del desglose de IVA o retención: base, porcentaje e importe. */
    public record TaxEntry(Field<String> base, Field<String> rate, Field<String> amount) {}

    /** Campos de un albarán, con los nombres de {@code DeliveryNoteExtraction}. */
    public record DeliveryNoteFields(
            Field<String> number,
            Field<String> date,
            Field<String> deliveryAddress,
            Field<String> orderReference,
            Field<String> relatedInvoiceNumber,
            Field<String> carrier,
            Field<Integer> packageCount,
            Field<String> totalWeight,
            Field<String> weightUnit,
            Field<Boolean> receiptSignaturePresent,
            Field<String> total,
            Field<String> currency,
            DeliveryNoteParty supplier,
            DeliveryNoteParty customer,
            List<DeliveryNoteLine> lines) implements Fields {}

    /** Proveedor o cliente de un albarán. */
    public record DeliveryNoteParty(Field<String> name, Field<String> taxId) {}

    /** Línea de un albarán. */
    public record DeliveryNoteLine(
            Field<String> articleCode,
            Field<String> description,
            Field<String> quantity,
            Field<String> unit,
            Field<String> unitPrice,
            Field<String> amount) {}

    /** Incidencia de formato: valor bruto que no se pudo normalizar. */
    public record FormatIssue(String path, String rawValue, Integer page, String quote) {}

    /** Validación: decisión y hallazgos, en orden. */
    public record Validation(String decision, List<Finding> findings) {}

    /**
     * Hallazgo de la validación. {@code message} sale en el idioma de la respuesta ({@code Accept-Language}),
     * generado con la plantilla {@code finding.<code>} y los argumentos del hallazgo; {@code code}, {@code severity} y
     * {@code path} no se traducen.
     */
    public record Finding(String code, String severity, String path, String message) {}

    /** Procesado del PDF. */
    public record Processing(
            String fileName,
            long sizeBytes,
            int pageCount,
            List<Integer> ocrPages,
            List<Page> pages,
            List<Warning> warnings,
            long durationMillis) {}

    /** Página procesada, sin su texto. */
    public record Page(int number, String source, Integer ocrDpi) {}

    /**
     * Aviso del procesado; {@code page} es {@code null} en {@code NO_TEXT_IN_DOCUMENT}. {@code message} sale en el
     * idioma de la respuesta ({@code Accept-Language}), generado con la plantilla {@code warning.<code>} y los
     * argumentos del aviso, sin el detalle técnico del OCR; {@code code} no se traduce.
     */
    public record Warning(String code, Integer page, String message) {}

    /** Uso del LLM: llamadas en orden y totales. */
    public record Llm(
            List<LlmCall> calls,
            long totalInputTokens,
            long totalOutputTokens,
            long totalLatencyMillis,
            String totalEstimatedCostUsd) {}

    /** Llamada al LLM con su etapa y sus metadatos. */
    public record LlmCall(
            String stage,
            String provider,
            String model,
            String promptVersion,
            long inputTokens,
            long outputTokens,
            long latencyMillis,
            String estimatedCostUsd) {}

    /**
     * Revisión: estado, versión que hay que enviar en la siguiente acción, rutas corregidas, extracción y validación
     * actuales ({@code null} si no se extrajo) e historial.
     */
    public record Review(
            String status,
            int version,
            List<String> correctedPaths,
            Extraction extraction,
            Validation validation,
            List<ReviewAction> history) {}

    /**
     * Acción del historial. {@code reviewer} y {@code reason} se devuelven tal como se escribieron; nadie comprueba el
     * nombre. {@code changes} está vacía en las aprobaciones y los rechazos.
     */
    public record ReviewAction(
            int version, String type, String reviewer, String reason, String createdAt, List<ReviewChange> changes) {}

    /** Cambio aplicado; {@code removedEntry} solo lleva datos en {@code REMOVE}. */
    public record ReviewChange(
            String op, String path, String previousValue, String newValue, Map<String, String> removedEntry) {}
}
