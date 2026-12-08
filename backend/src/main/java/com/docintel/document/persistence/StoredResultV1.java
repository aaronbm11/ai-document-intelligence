package com.docintel.document.persistence;

import java.util.List;

/**
 * Formato v1 de la columna {@code document.result}: records propios de la persistencia, independientes del DTO de la
 * API y de los records del dominio. Claves en camelCase, todas presentes y {@code null} cuando falta el dato. Los
 * decimales van como cadena con {@code toPlainString()} (conservan su escala) y las fechas como {@code "YYYY-MM-DD"}.
 * {@code fileName}, {@code sizeBytes}, {@code pageCount}, {@code status} y {@code outcome} van en columnas, y los
 * metadatos de las llamadas al LLM en {@code llm_call}.
 *
 * @param processing procesado del PDF, con el texto de cada página
 * @param classification clasificación, o {@code null} sin texto
 * @param extraction extracción, o {@code null} si no se extrajo
 * @param validation validación, o {@code null} si no se extrajo
 */
record StoredResultV1(Processing processing, Classification classification, Extraction extraction,
        Validation validation) {

    /** Procesado: duración en nanosegundos, páginas con OCR, páginas con su texto y avisos. */
    record Processing(long durationNanos, List<Integer> ocrPages, List<Page> pages, List<Warning> warnings) {}

    /** Página con su origen, el DPI del OCR (o {@code null}) y su texto. */
    record Page(int number, String source, Integer ocrDpi, String text) {}

    /** Aviso con su código, página (o {@code null}), diagnóstico y argumentos. */
    record Warning(String code, Integer page, String message, List<String> args) {}

    /** Clasificación: candidatos y motivo. */
    record Classification(List<String> candidates, String reason) {}

    /**
     * Extracción: tipo, campos e incidencias de formato. {@code fields} es un {@link InvoiceFields} o un
     * {@link DeliveryNoteFields} según {@code type}; se guarda como objeto JSON y se lee en dos pasos.
     */
    record Extraction(String type, Object fields, List<FormatIssue> formatIssues) {}

    /** Hoja {@code {value, page, quote}}; ausente, los tres a {@code null}. */
    record Field<T>(T value, Integer page, String quote) {}

    /** Campos de una factura, con los nombres de {@code InvoiceExtraction}. */
    record InvoiceFields(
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
            TaxEntry withholding) {}

    record InvoiceParty(Field<String> name, Field<String> taxId, Field<String> address) {}

    record InvoiceLine(Field<String> description, Field<String> quantity, Field<String> unitPrice,
            Field<String> amount) {}

    record TaxEntry(Field<String> base, Field<String> rate, Field<String> amount) {}

    /** Campos de un albarán, con los nombres de {@code DeliveryNoteExtraction}. */
    record DeliveryNoteFields(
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
            List<DeliveryNoteLine> lines) {}

    record DeliveryNoteParty(Field<String> name, Field<String> taxId) {}

    record DeliveryNoteLine(Field<String> articleCode, Field<String> description, Field<String> quantity,
            Field<String> unit, Field<String> unitPrice, Field<String> amount) {}

    /** Incidencia de formato. */
    record FormatIssue(String path, String rawValue, Integer page, String quote) {}

    /** Validación: decisión y hallazgos. */
    record Validation(String decision, List<Finding> findings) {}

    /** Hallazgo con código, severidad, ruta y argumentos. */
    record Finding(String code, String severity, String path, List<String> args) {}
}
