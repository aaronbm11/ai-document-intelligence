package com.docintel.evaluation;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.InvoiceExtraction;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * Comparación de campos (decisión 9 del diseño): cada campo se compara solo por su {@code value}, con reglas por clase
 * de campo. Las líneas y el desglose de IVA se comparan por posición.
 */
public final class FieldComparison {

    /** Comparación de una lista (líneas o desglose) de un documento. */
    public record ListComparison(int correct, int expected, int extracted) {

        /** Denominador del acierto: el máximo entre esperadas y extraídas. */
        public int denominator() {
            return Math.max(expected, extracted);
        }

        public boolean exactCount() {
            return expected == extracted;
        }
    }

    private FieldComparison() {}

    /**
     * Compara un valor esperado con el extraído; la regla depende del último segmento de la ruta y de la clase del
     * valor.
     */
    public static FieldResult compare(String path, Object expected, Object actual) {
        if (expected == null) {
            return actual == null ? FieldResult.CORRECTO : FieldResult.INVENTADO;
        }
        if (actual == null) {
            return FieldResult.OMITIDO;
        }
        return equal(lastSegment(path), expected, actual) ? FieldResult.CORRECTO : FieldResult.DISTINTO;
    }

    private static boolean equal(String name, Object expected, Object actual) {
        if (expected instanceof BigDecimal e && actual instanceof BigDecimal a) {
            return e.compareTo(a) == 0;
        }
        if (expected instanceof String e && actual instanceof String a) {
            return switch (name) {
                case "taxId" -> taxId(e).equals(taxId(a));
                case "currency" -> e.toUpperCase(Locale.ROOT).equals(a.toUpperCase(Locale.ROOT));
                case "address", "deliveryAddress" -> text(e.replace(',', ' ')).equals(text(a.replace(',', ' ')));
                default -> text(e).equals(text(a));
            };
        }
        return Objects.equals(expected, actual);
    }

    /** NFC, espacios en blanco (con U+00A0 y U+202F) reducidos a uno, sin extremos y en minúsculas; las tildes cuentan. */
    static String text(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC)
                .replaceAll("[\\s\\u00A0\\u202F]+", " ").strip().toLowerCase(Locale.ROOT);
    }

    /** Como en la extracción: mayúsculas, sin espacios, guiones ni puntos y sin el prefijo {@code ES}. */
    static String taxId(String value) {
        String cleaned = value.toUpperCase(Locale.ROOT).replaceAll("[\\s\\u00A0\\u202F.\\-]+", "");
        return cleaned.startsWith("ES") ? cleaned.substring(2) : cleaned;
    }

    private static String lastSegment(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? path : path.substring(dot + 1);
    }

    /**
     * Campos de cabecera evaluados: los campos hoja que no están en {@code lines} ni en {@code taxBreakdown}, con las
     * partes y la retención, en el orden de los records (17 en una factura y 16 en un albarán).
     */
    public static SequencedMap<String, ExtractedField<?>> headerFields(ExtractionResult result) {
        SequencedMap<String, ExtractedField<?>> fields = new LinkedHashMap<>();
        switch (result) {
            case InvoiceExtraction invoice -> {
                fields.put("number", invoice.number());
                fields.put("series", invoice.series());
                fields.put("issueDate", invoice.issueDate());
                fields.put("dueDate", invoice.dueDate());
                fields.put("taxableBase", invoice.taxableBase());
                fields.put("total", invoice.total());
                fields.put("currency", invoice.currency());
                fields.put("paymentMethod", invoice.paymentMethod());
                fields.put("issuer.name", invoice.issuer().name());
                fields.put("issuer.taxId", invoice.issuer().taxId());
                fields.put("issuer.address", invoice.issuer().address());
                fields.put("recipient.name", invoice.recipient().name());
                fields.put("recipient.taxId", invoice.recipient().taxId());
                fields.put("recipient.address", invoice.recipient().address());
                fields.put("withholding.base", invoice.withholding().base());
                fields.put("withholding.rate", invoice.withholding().rate());
                fields.put("withholding.amount", invoice.withholding().amount());
            }
            case DeliveryNoteExtraction note -> {
                fields.put("number", note.number());
                fields.put("date", note.date());
                fields.put("deliveryAddress", note.deliveryAddress());
                fields.put("orderReference", note.orderReference());
                fields.put("relatedInvoiceNumber", note.relatedInvoiceNumber());
                fields.put("carrier", note.carrier());
                fields.put("packageCount", note.packageCount());
                fields.put("totalWeight", note.totalWeight());
                fields.put("weightUnit", note.weightUnit());
                fields.put("receiptSignaturePresent", note.receiptSignaturePresent());
                fields.put("total", note.total());
                fields.put("currency", note.currency());
                fields.put("supplier.name", note.supplier().name());
                fields.put("supplier.taxId", note.supplier().taxId());
                fields.put("customer.name", note.customer().name());
                fields.put("customer.taxId", note.customer().taxId());
            }
        }
        return fields;
    }

    /**
     * Compara los campos de cabecera. Si no hay extracción o es de otro tipo, todos dan {@code SIN_EXTRACCION}.
     *
     * @param actual extracción obtenida, o {@code null}
     */
    public static SequencedMap<String, FieldResult> compareHeader(ExtractionResult expected, ExtractionResult actual) {
        SequencedMap<String, FieldResult> results = new LinkedHashMap<>();
        SequencedMap<String, ExtractedField<?>> expectedFields = headerFields(expected);
        if (actual == null || actual.type() != expected.type()) {
            expectedFields.keySet().forEach(path -> results.put(path, FieldResult.SIN_EXTRACCION));
            return results;
        }
        SequencedMap<String, ExtractedField<?>> actualFields = headerFields(actual);
        expectedFields.forEach((path, field) ->
                results.put(path, compare(path, field.value(), actualFields.get(path).value())));
        return results;
    }

    /** Compara las líneas por posición; una línea es correcta si todos sus campos son {@code CORRECTO}. */
    public static ListComparison compareLines(ExtractionResult expected, ExtractionResult actual) {
        List<List<ExtractedField<?>>> expectedRows = lineRows(expected);
        if (actual == null || actual.type() != expected.type()) {
            return new ListComparison(0, expectedRows.size(), 0);
        }
        return compareRows("lines", expectedRows, lineRows(actual), lineNames(expected));
    }

    /** Compara el desglose de IVA por posición (solo facturas; un albarán da 0 de 0). */
    public static ListComparison compareTaxBreakdown(ExtractionResult expected, ExtractionResult actual) {
        if (!(expected instanceof InvoiceExtraction invoice)) {
            return new ListComparison(0, 0, 0);
        }
        List<List<ExtractedField<?>>> expectedRows = taxRows(invoice);
        if (!(actual instanceof InvoiceExtraction actualInvoice)) {
            return new ListComparison(0, expectedRows.size(), 0);
        }
        return compareRows("taxBreakdown", expectedRows, taxRows(actualInvoice), List.of("base", "rate", "amount"));
    }

    private static ListComparison compareRows(String list, List<List<ExtractedField<?>>> expected,
            List<List<ExtractedField<?>>> actual, List<String> names) {
        int correct = 0;
        for (int i = 0; i < Math.min(expected.size(), actual.size()); i++) {
            boolean all = true;
            for (int f = 0; f < names.size(); f++) {
                String path = list + "[" + i + "]." + names.get(f);
                if (compare(path, expected.get(i).get(f).value(), actual.get(i).get(f).value())
                        != FieldResult.CORRECTO) {
                    all = false;
                }
            }
            if (all) {
                correct++;
            }
        }
        return new ListComparison(correct, expected.size(), actual.size());
    }

    private static List<String> lineNames(ExtractionResult result) {
        return result instanceof InvoiceExtraction
                ? List.of("description", "quantity", "unitPrice", "amount")
                : List.of("articleCode", "description", "quantity", "unit", "unitPrice", "amount");
    }

    private static List<List<ExtractedField<?>>> lineRows(ExtractionResult result) {
        return switch (result) {
            case InvoiceExtraction invoice -> invoice.lines().stream()
                    .map(l -> List.<ExtractedField<?>>of(l.description(), l.quantity(), l.unitPrice(), l.amount()))
                    .toList();
            case DeliveryNoteExtraction note -> note.lines().stream()
                    .map(l -> List.<ExtractedField<?>>of(l.articleCode(), l.description(), l.quantity(), l.unit(),
                            l.unitPrice(), l.amount()))
                    .toList();
        };
    }

    private static List<List<ExtractedField<?>>> taxRows(InvoiceExtraction invoice) {
        return invoice.taxBreakdown().stream()
                .map(t -> List.<ExtractedField<?>>of(t.base(), t.rate(), t.amount())).toList();
    }

    /** Número de campos hoja con valor: cabecera (con la retención), líneas y desglose, cada uno una vez. */
    public static int presentLeafCount(ExtractionResult result) {
        int count = (int) headerFields(result).values().stream().filter(ExtractedField::isPresent).count();
        for (List<ExtractedField<?>> row : lineRows(result)) {
            count += (int) row.stream().filter(ExtractedField::isPresent).count();
        }
        if (result instanceof InvoiceExtraction invoice) {
            for (List<ExtractedField<?>> row : taxRows(invoice)) {
                count += (int) row.stream().filter(ExtractedField::isPresent).count();
            }
        }
        return count;
    }
}
