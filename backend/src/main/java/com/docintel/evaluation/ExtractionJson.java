package com.docintel.evaluation;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.InvoiceExtraction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Formato JSON de un resultado normalizado, el mismo en las etiquetas del dataset y en los intentos: cada campo hoja es
 * {@code {value, page, quote}}. En {@code value}, importes, cantidades, tipos y pesos son cadenas decimales
 * ({@code "181.50"}), las fechas cadenas ISO, {@code packageCount} un entero JSON y {@code receiptSignaturePresent}
 * {@code true} o {@code null}. Una clave que falta es un campo ausente; una clave desconocida o un valor con otro tipo
 * JSON producen {@link IllegalArgumentException} con la ruta. Las incidencias de formato y los metadatos no se guardan.
 */
final class ExtractionJson {

    private static final Pattern DECIMAL = Pattern.compile("^-?\\d+(\\.\\d+)?$");
    private static final Set<String> FIELD_KEYS = Set.of("value", "page", "quote");

    private ExtractionJson() {}

    /** Clase de valor de un campo. */
    private enum Kind { TEXT, DECIMAL, DATE, INTEGER, AFFIRMATIVE }

    // ---------------------------------------------------------------- escritura

    static ObjectNode write(ExtractionResult result) {
        return switch (result) {
            case InvoiceExtraction invoice -> writeInvoice(invoice);
            case DeliveryNoteExtraction note -> writeDeliveryNote(note);
        };
    }

    private static ObjectNode writeInvoice(InvoiceExtraction invoice) {
        ObjectNode node = Json.object();
        node.set("number", field(invoice.number()));
        node.set("series", field(invoice.series()));
        node.set("issueDate", field(invoice.issueDate()));
        node.set("dueDate", field(invoice.dueDate()));
        node.set("taxableBase", field(invoice.taxableBase()));
        node.set("total", field(invoice.total()));
        node.set("currency", field(invoice.currency()));
        node.set("paymentMethod", field(invoice.paymentMethod()));
        node.set("issuer", party(invoice.issuer()));
        node.set("recipient", party(invoice.recipient()));
        ArrayNode lines = node.putArray("lines");
        for (InvoiceExtraction.Line line : invoice.lines()) {
            ObjectNode item = lines.addObject();
            item.set("description", field(line.description()));
            item.set("quantity", field(line.quantity()));
            item.set("unitPrice", field(line.unitPrice()));
            item.set("amount", field(line.amount()));
        }
        ArrayNode taxes = node.putArray("taxBreakdown");
        for (InvoiceExtraction.TaxEntry tax : invoice.taxBreakdown()) {
            ObjectNode item = taxes.addObject();
            item.set("base", field(tax.base()));
            item.set("rate", field(tax.rate()));
            item.set("amount", field(tax.amount()));
        }
        ObjectNode withholding = node.putObject("withholding");
        withholding.set("base", field(invoice.withholding().base()));
        withholding.set("rate", field(invoice.withholding().rate()));
        withholding.set("amount", field(invoice.withholding().amount()));
        return node;
    }

    private static ObjectNode party(InvoiceExtraction.Party party) {
        ObjectNode node = Json.object();
        node.set("name", field(party.name()));
        node.set("taxId", field(party.taxId()));
        node.set("address", field(party.address()));
        return node;
    }

    private static ObjectNode writeDeliveryNote(DeliveryNoteExtraction note) {
        ObjectNode node = Json.object();
        node.set("number", field(note.number()));
        node.set("date", field(note.date()));
        node.set("deliveryAddress", field(note.deliveryAddress()));
        node.set("orderReference", field(note.orderReference()));
        node.set("relatedInvoiceNumber", field(note.relatedInvoiceNumber()));
        node.set("carrier", field(note.carrier()));
        node.set("packageCount", field(note.packageCount()));
        node.set("totalWeight", field(note.totalWeight()));
        node.set("weightUnit", field(note.weightUnit()));
        node.set("receiptSignaturePresent", field(note.receiptSignaturePresent()));
        node.set("total", field(note.total()));
        node.set("currency", field(note.currency()));
        for (String name : List.of("supplier", "customer")) {
            DeliveryNoteExtraction.Party party = name.equals("supplier") ? note.supplier() : note.customer();
            ObjectNode item = node.putObject(name);
            item.set("name", field(party.name()));
            item.set("taxId", field(party.taxId()));
        }
        ArrayNode lines = node.putArray("lines");
        for (DeliveryNoteExtraction.Line line : note.lines()) {
            ObjectNode item = lines.addObject();
            item.set("articleCode", field(line.articleCode()));
            item.set("description", field(line.description()));
            item.set("quantity", field(line.quantity()));
            item.set("unit", field(line.unit()));
            item.set("unitPrice", field(line.unitPrice()));
            item.set("amount", field(line.amount()));
        }
        return node;
    }

    private static ObjectNode field(ExtractedField<?> field) {
        ObjectNode node = Json.object();
        Object value = field.value();
        switch (value) {
            case null -> node.putNull("value");
            case BigDecimal decimal -> node.put("value", decimal.toPlainString());
            case LocalDate date -> node.put("value", date.toString());
            case Integer integer -> node.put("value", integer);
            case Boolean bool -> node.put("value", bool);
            case String text -> node.put("value", text);
            default -> throw new IllegalStateException("tipo de valor no previsto: " + value.getClass());
        }
        if (field.page() == null) {
            node.putNull("page");
        } else {
            node.put("page", field.page());
        }
        if (field.quote() == null) {
            node.putNull("quote");
        } else {
            node.put("quote", field.quote());
        }
        return node;
    }

    // ---------------------------------------------------------------- lectura

    /**
     * Lee un resultado del tipo dado.
     *
     * @throws IllegalArgumentException si el JSON no tiene la forma del tipo
     */
    static ExtractionResult read(DocumentType type, JsonNode node) {
        return switch (type) {
            case INVOICE -> readInvoice(node);
            case DELIVERY_NOTE -> readDeliveryNote(node);
            case UNSUPPORTED -> throw new IllegalArgumentException("UNSUPPORTED no tiene extracción");
        };
    }

    private static InvoiceExtraction readInvoice(JsonNode node) {
        String w = "extraction";
        Json.requireObject(node, w, Set.of("number", "series", "issueDate", "dueDate", "taxableBase", "total",
                "currency", "paymentMethod", "issuer", "recipient", "lines", "taxBreakdown", "withholding"));
        List<InvoiceExtraction.Line> lines = new ArrayList<>();
        List<JsonNode> rawLines = items(node, "lines", w);
        for (int i = 0; i < rawLines.size(); i++) {
            JsonNode line = rawLines.get(i);
            String p = w + ".lines[" + i + "]";
            Json.requireObject(line, p, Set.of("description", "quantity", "unitPrice", "amount"));
            lines.add(new InvoiceExtraction.Line(text(line, "description", p), decimal(line, "quantity", p),
                    decimal(line, "unitPrice", p), decimal(line, "amount", p)));
        }
        List<InvoiceExtraction.TaxEntry> taxes = new ArrayList<>();
        List<JsonNode> rawTaxes = items(node, "taxBreakdown", w);
        for (int i = 0; i < rawTaxes.size(); i++) {
            JsonNode tax = rawTaxes.get(i);
            String p = w + ".taxBreakdown[" + i + "]";
            Json.requireObject(tax, p, Set.of("base", "rate", "amount"));
            taxes.add(new InvoiceExtraction.TaxEntry(decimal(tax, "base", p), decimal(tax, "rate", p),
                    decimal(tax, "amount", p)));
        }
        JsonNode withholding = nested(node, "withholding", w, Set.of("base", "rate", "amount"));
        String pw = w + ".withholding";
        return new InvoiceExtraction(text(node, "number", w), text(node, "series", w), date(node, "issueDate", w),
                date(node, "dueDate", w), decimal(node, "taxableBase", w), decimal(node, "total", w),
                text(node, "currency", w), text(node, "paymentMethod", w), invoiceParty(node, "issuer"),
                invoiceParty(node, "recipient"), lines, taxes,
                new InvoiceExtraction.Withholding(decimal(withholding, "base", pw), decimal(withholding, "rate", pw),
                        decimal(withholding, "amount", pw)),
                List.of(), Optional.empty());
    }

    private static InvoiceExtraction.Party invoiceParty(JsonNode root, String name) {
        JsonNode party = nested(root, name, "extraction", Set.of("name", "taxId", "address"));
        String p = "extraction." + name;
        return new InvoiceExtraction.Party(text(party, "name", p), text(party, "taxId", p),
                text(party, "address", p));
    }

    private static DeliveryNoteExtraction readDeliveryNote(JsonNode node) {
        String w = "extraction";
        Json.requireObject(node, w, Set.of("number", "date", "deliveryAddress", "orderReference",
                "relatedInvoiceNumber", "carrier", "packageCount", "totalWeight", "weightUnit",
                "receiptSignaturePresent", "total", "currency", "supplier", "customer", "lines"));
        List<DeliveryNoteExtraction.Line> lines = new ArrayList<>();
        List<JsonNode> rawLines = items(node, "lines", w);
        for (int i = 0; i < rawLines.size(); i++) {
            JsonNode line = rawLines.get(i);
            String p = w + ".lines[" + i + "]";
            Json.requireObject(line, p,
                    Set.of("articleCode", "description", "quantity", "unit", "unitPrice", "amount"));
            lines.add(new DeliveryNoteExtraction.Line(text(line, "articleCode", p), text(line, "description", p),
                    decimal(line, "quantity", p), text(line, "unit", p), decimal(line, "unitPrice", p),
                    decimal(line, "amount", p)));
        }
        return new DeliveryNoteExtraction(text(node, "number", w), date(node, "date", w),
                text(node, "deliveryAddress", w), text(node, "orderReference", w),
                text(node, "relatedInvoiceNumber", w), text(node, "carrier", w), integer(node, "packageCount", w),
                decimal(node, "totalWeight", w), text(node, "weightUnit", w),
                affirmative(node, "receiptSignaturePresent", w), decimal(node, "total", w),
                text(node, "currency", w), deliveryParty(node, "supplier"), deliveryParty(node, "customer"), lines,
                List.of(), Optional.empty());
    }

    private static DeliveryNoteExtraction.Party deliveryParty(JsonNode root, String name) {
        JsonNode party = nested(root, name, "extraction", Set.of("name", "taxId"));
        String p = "extraction." + name;
        return new DeliveryNoteExtraction.Party(text(party, "name", p), text(party, "taxId", p));
    }

    /** Objeto anidado; si falta o es {@code null}, un objeto vacío (todos sus campos ausentes). */
    private static JsonNode nested(JsonNode root, String name, String where, Set<String> keys) {
        JsonNode node = root.get(name);
        if (node == null || node.isNull()) {
            return Json.object();
        }
        Json.requireObject(node, where + "." + name, keys);
        return node;
    }

    private static List<JsonNode> items(JsonNode root, String name, String where) {
        JsonNode node = root.get(name);
        if (node == null || node.isNull()) {
            return List.of();
        }
        return Json.list(root, name, where);
    }

    private static ExtractedField<String> text(JsonNode parent, String name, String where) {
        return field(parent, name, where, Kind.TEXT);
    }

    private static ExtractedField<BigDecimal> decimal(JsonNode parent, String name, String where) {
        return field(parent, name, where, Kind.DECIMAL);
    }

    private static ExtractedField<LocalDate> date(JsonNode parent, String name, String where) {
        return field(parent, name, where, Kind.DATE);
    }

    private static ExtractedField<Integer> integer(JsonNode parent, String name, String where) {
        return field(parent, name, where, Kind.INTEGER);
    }

    private static ExtractedField<Boolean> affirmative(JsonNode parent, String name, String where) {
        return field(parent, name, where, Kind.AFFIRMATIVE);
    }

    @SuppressWarnings("unchecked")
    private static <T> ExtractedField<T> field(JsonNode parent, String name, String where, Kind kind) {
        String path = where + "." + name;
        JsonNode node = parent.get(name);
        if (node == null || node.isNull()) {
            return ExtractedField.absent();
        }
        Json.requireObject(node, path, FIELD_KEYS);
        JsonNode raw = node.get("value");
        Integer page = null;
        JsonNode rawPage = node.get("page");
        if (rawPage != null && !rawPage.isNull()) {
            if (!rawPage.isIntegralNumber() || !rawPage.canConvertToInt()) {
                throw new IllegalArgumentException(path + ".page debe ser un entero o null");
            }
            page = rawPage.intValue();
        }
        String quote = Json.optionalText(node, "quote", path);
        Object value = raw == null || raw.isNull() ? null : value(raw, kind, path + ".value");
        try {
            return (ExtractedField<T>) new ExtractedField<>(value, page, quote);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(path + ": " + e.getMessage());
        }
    }

    private static Object value(JsonNode raw, Kind kind, String path) {
        switch (kind) {
            case TEXT -> {
                if (!raw.isString()) {
                    throw new IllegalArgumentException(path + " debe ser un texto");
                }
                return raw.stringValue();
            }
            case DECIMAL -> {
                if (!raw.isString() || !DECIMAL.matcher(raw.stringValue()).matches()) {
                    throw new IllegalArgumentException(path + " debe ser una cadena decimal como \"181.50\"");
                }
                return new BigDecimal(raw.stringValue());
            }
            case DATE -> {
                if (!raw.isString()) {
                    throw new IllegalArgumentException(path + " debe ser una fecha ISO como texto");
                }
                try {
                    return LocalDate.parse(raw.stringValue());
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException(path + " debe ser una fecha ISO: " + raw.stringValue());
                }
            }
            case INTEGER -> {
                if (!raw.isIntegralNumber() || !raw.canConvertToInt()) {
                    throw new IllegalArgumentException(path + " debe ser un entero JSON");
                }
                return raw.intValue();
            }
            case AFFIRMATIVE -> {
                if (!raw.isBoolean() || !raw.booleanValue()) {
                    throw new IllegalArgumentException(path + " solo admite true o null");
                }
                return Boolean.TRUE;
            }
            default -> throw new IllegalStateException("clase de campo no prevista: " + kind);
        }
    }
}
