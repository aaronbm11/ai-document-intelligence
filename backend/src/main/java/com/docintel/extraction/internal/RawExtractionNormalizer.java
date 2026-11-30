package com.docintel.extraction.internal;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.FormatIssue;
import com.docintel.extraction.InvoiceExtraction;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/**
 * Convierte la salida bruta de un extractor (JSON con los valores como texto literal del documento, descrita por
 * {@code schemas/invoice.schema.json} y {@code schemas/delivery-note.schema.json}) en el resultado normalizado.
 *
 * <p>Nunca falla por un valor mal formado ni por un campo que falte: el campo queda ausente y, si traía un valor
 * que no se pudo normalizar, se registra una {@link FormatIssue} con su ruta. Un campo bruto con valor nulo o con
 * un texto vacío o formado solo por espacios se normaliza como ausente aunque traiga página o cita. No se infiere
 * ningún valor.
 */
public final class RawExtractionNormalizer {

    /** Normaliza según el tipo; solo admite {@code INVOICE} y {@code DELIVERY_NOTE}. */
    public ExtractionResult normalize(DocumentType type, JsonNode raw) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case INVOICE -> normalizeInvoice(raw);
            case DELIVERY_NOTE -> normalizeDeliveryNote(raw);
            case UNSUPPORTED -> throw new IllegalArgumentException("UNSUPPORTED no tiene salida de extracción");
        };
    }

    public InvoiceExtraction normalizeInvoice(JsonNode raw) {
        Context ctx = new Context();
        JsonNode root = objectOrMissing(raw);

        var number = ctx.text(root, "number");
        var series = ctx.text(root, "series");
        var issueDate = ctx.leaf(root, "issueDate", DateParser::parse);
        var dueDate = ctx.leaf(root, "dueDate", DateParser::parse);
        var taxableBase = ctx.amount(root, "taxableBase");
        var total = ctx.amount(root, "total");
        var currency = ctx.leaf(root, "currency", CurrencyParser::parse);
        var paymentMethod = ctx.text(root, "paymentMethod");
        var issuer = invoiceParty(ctx, root, "issuer");
        var recipient = invoiceParty(ctx, root, "recipient");

        List<InvoiceExtraction.Line> lines = new ArrayList<>();
        List<JsonNode> rawLines = ctx.array(root, "lines");
        for (int i = 0; i < rawLines.size(); i++) {
            JsonNode line = rawLines.get(i);
            String p = "lines[" + i + "].";
            lines.add(new InvoiceExtraction.Line(
                    ctx.text(line, "description", p),
                    ctx.amount(line, "quantity", p),
                    ctx.amount(line, "unitPrice", p),
                    ctx.amount(line, "amount", p)));
        }

        List<InvoiceExtraction.TaxEntry> taxBreakdown = new ArrayList<>();
        List<JsonNode> rawTaxes = ctx.array(root, "taxBreakdown");
        for (int i = 0; i < rawTaxes.size(); i++) {
            JsonNode tax = rawTaxes.get(i);
            String p = "taxBreakdown[" + i + "].";
            taxBreakdown.add(new InvoiceExtraction.TaxEntry(
                    ctx.amount(tax, "base", p),
                    ctx.leaf(tax, "rate", p, PercentageParser::parse),
                    ctx.amount(tax, "amount", p)));
        }

        JsonNode rawWithholding = ctx.object(root.path("withholding"), "withholding");
        var withholding = new InvoiceExtraction.Withholding(
                ctx.amount(rawWithholding, "base", "withholding."),
                ctx.leaf(rawWithholding, "rate", "withholding.", PercentageParser::parse),
                ctx.amount(rawWithholding, "amount", "withholding."));

        return new InvoiceExtraction(number, series, issueDate, dueDate, taxableBase, total, currency,
                paymentMethod, issuer, recipient, lines, taxBreakdown, withholding, ctx.issues, Optional.empty());
    }

    public DeliveryNoteExtraction normalizeDeliveryNote(JsonNode raw) {
        Context ctx = new Context();
        JsonNode root = objectOrMissing(raw);

        var number = ctx.text(root, "number");
        var date = ctx.leaf(root, "date", DateParser::parse);
        var deliveryAddress = ctx.text(root, "deliveryAddress");
        var orderReference = ctx.text(root, "orderReference");
        var relatedInvoiceNumber = ctx.text(root, "relatedInvoiceNumber");
        var carrier = ctx.text(root, "carrier");
        var packageCount = ctx.leaf(root, "packageCount", RawExtractionNormalizer::parseInteger);
        var totalWeight = ctx.amount(root, "totalWeight");
        var weightUnit = ctx.text(root, "weightUnit");
        var receiptSignaturePresent = ctx.affirmative(root, "receiptSignaturePresent");
        var total = ctx.amount(root, "total");
        var currency = ctx.leaf(root, "currency", CurrencyParser::parse);
        var supplier = deliveryParty(ctx, root, "supplier");
        var customer = deliveryParty(ctx, root, "customer");

        List<DeliveryNoteExtraction.Line> lines = new ArrayList<>();
        List<JsonNode> rawLines = ctx.array(root, "lines");
        for (int i = 0; i < rawLines.size(); i++) {
            JsonNode line = rawLines.get(i);
            String p = "lines[" + i + "].";
            lines.add(new DeliveryNoteExtraction.Line(
                    ctx.text(line, "articleCode", p),
                    ctx.text(line, "description", p),
                    ctx.amount(line, "quantity", p),
                    ctx.text(line, "unit", p),
                    ctx.amount(line, "unitPrice", p),
                    ctx.amount(line, "amount", p)));
        }

        return new DeliveryNoteExtraction(number, date, deliveryAddress, orderReference, relatedInvoiceNumber,
                carrier, packageCount, totalWeight, weightUnit, receiptSignaturePresent, total, currency, supplier,
                customer, lines, ctx.issues, Optional.empty());
    }

    private static InvoiceExtraction.Party invoiceParty(Context ctx, JsonNode root, String name) {
        JsonNode party = ctx.object(root.path(name), name);
        String p = name + ".";
        return new InvoiceExtraction.Party(
                ctx.text(party, "name", p),
                ctx.leaf(party, "taxId", p, TaxIdNormalizer::normalize),
                ctx.text(party, "address", p));
    }

    private static DeliveryNoteExtraction.Party deliveryParty(Context ctx, JsonNode root, String name) {
        JsonNode party = ctx.object(root.path(name), name);
        String p = name + ".";
        return new DeliveryNoteExtraction.Party(
                ctx.text(party, "name", p),
                ctx.leaf(party, "taxId", p, TaxIdNormalizer::normalize));
    }

    /** Entero exacto (por ejemplo, número de bultos): {@code "2,5"} no es entero. */
    private static Optional<Integer> parseInteger(String text) {
        return AmountParser.parseNumber(text).flatMap(number -> {
            try {
                return Optional.of(number.intValueExact());
            } catch (ArithmeticException e) {
                return Optional.empty();
            }
        });
    }

    private static JsonNode objectOrMissing(JsonNode node) {
        return node != null && node.isObject() ? node : tools.jackson.databind.node.MissingNode.getInstance();
    }

    /** Estado de una normalización: acumula las incidencias de formato en el orden de recorrido. */
    private static final class Context {

        private final List<FormatIssue> issues = new ArrayList<>();

        ExtractedField<String> text(JsonNode parent, String name) {
            return text(parent, name, "");
        }

        ExtractedField<String> text(JsonNode parent, String name, String prefix) {
            return leaf(parent, name, prefix, Optional::of);
        }

        ExtractedField<BigDecimal> amount(JsonNode parent, String name) {
            return amount(parent, name, "");
        }

        ExtractedField<BigDecimal> amount(JsonNode parent, String name, String prefix) {
            return leaf(parent, name, prefix, AmountParser::parse);
        }

        <T> ExtractedField<T> leaf(JsonNode parent, String name, Function<String, Optional<T>> parser) {
            return leaf(parent, name, "", parser);
        }

        /** Campo de texto: el valor bruto debe ser una cadena y el parser debe aceptarla. */
        <T> ExtractedField<T> leaf(
                JsonNode parent, String name, String prefix, Function<String, Optional<T>> parser) {
            return field(parent, name, prefix, value -> value.isString()
                    ? parser.apply(value.stringValue())
                    : Optional.empty());
        }

        /** Campo afirmativo: solo {@code true}; {@code false} u otro valor es incidencia de formato. */
        ExtractedField<Boolean> affirmative(JsonNode parent, String name) {
            return field(parent, name, "", value -> value.isBoolean() && value.booleanValue()
                    ? Optional.of(Boolean.TRUE)
                    : Optional.empty());
        }

        /**
         * Objeto anidado (parte, retención o elemento de lista). Si existe, no es nulo y no es un objeto, se registra
         * una incidencia de formato en su ruta y se trata como vacío.
         */
        JsonNode object(JsonNode node, String path) {
            if (node == null || node.isMissingNode() || node.isNull()) {
                return tools.jackson.databind.node.MissingNode.getInstance();
            }
            if (!node.isObject()) {
                issues.add(new FormatIssue(path, node.toString(), null, null));
                return tools.jackson.databind.node.MissingNode.getInstance();
            }
            return node;
        }

        List<JsonNode> array(JsonNode parent, String name) {
            JsonNode node = parent.path(name);
            List<JsonNode> items = new ArrayList<>();
            if (node.isMissingNode() || node.isNull()) {
                return items;
            }
            if (!node.isArray()) {
                issues.add(new FormatIssue(name, node.toString(), null, null));
                return items;
            }
            for (int i = 0; i < node.size(); i++) {
                items.add(object(node.get(i), name + "[" + i + "]"));
            }
            return items;
        }

        private <T> ExtractedField<T> field(
                JsonNode parent, String name, String prefix, Function<JsonNode, Optional<T>> parser) {
            String path = prefix + name;
            JsonNode node = parent.path(name);
            if (node.isMissingNode() || node.isNull()) {
                return ExtractedField.absent();
            }
            if (!node.isObject()) {
                issues.add(new FormatIssue(path, node.toString(), null, null));
                return ExtractedField.absent();
            }
            JsonNode value = node.path("value");
            if (value.isMissingNode() || value.isNull()) {
                return ExtractedField.absent(); // sin valor no hay nada que respaldar
            }
            if (value.isString() && Spaces.isBlank(value.stringValue())) {
                return ExtractedField.absent(); // texto en blanco equivale a campo ausente
            }
            String rawValue = value.isString() ? value.stringValue() : value.toString();
            JsonNode pageNode = node.path("page");
            JsonNode quoteNode = node.path("quote");
            String quote = quoteNode.isString() ? quoteNode.stringValue() : null;
            boolean pageIsInteger = pageNode.isMissingNode() || pageNode.isNull()
                    || (pageNode.isIntegralNumber() && pageNode.canConvertToInt());
            Integer page = pageIsInteger && pageNode.isIntegralNumber() ? pageNode.intValue() : null;
            boolean quoteIsValid = quoteNode.isMissingNode() || quoteNode.isNull() || quoteNode.isString();

            if (!pageIsInteger || !quoteIsValid || (page != null && page < 1)) {
                issues.add(new FormatIssue(path, rawValue, page, quote));
                return ExtractedField.absent();
            }
            Optional<T> parsed = parser.apply(value);
            if (parsed.isEmpty()) {
                issues.add(new FormatIssue(path, rawValue, page, quote));
                return ExtractedField.absent();
            }
            return new ExtractedField<>(parsed.get(), page, quote);
        }
    }
}
