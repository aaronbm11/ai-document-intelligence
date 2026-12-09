package com.docintel.evaluation.dataset;

import com.docintel.evaluation.DatasetLabel;
import com.docintel.evaluation.ExpectedDecision;
import com.docintel.evaluation.ExpectedFinding;
import com.docintel.evaluation.dataset.DatasetCatalog.Address;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * Dibuja una factura y construye su etiqueta a partir de los mismos datos: cada campo de la etiqueta toma la página en
 * la que se dibuja y, como cita, el texto exacto que se dibuja.
 */
final class InvoiceWriter {

    /**
     * Descripción de una factura del dataset.
     *
     * @param rates tipos de IVA, en el orden del desglose; la línea {@code i} lleva {@code rates[i % n]}
     * @param irpf tipo de IRPF, o {@code null}
     * @param breakAfter posiciones de línea (desde 1) tras las que se empieza página nueva
     */
    record Spec(String id, Layout layout, int lines, List<Integer> rates, Integer irpf, boolean services,
            boolean scanned, boolean pilot, Seeded seeded, boolean longDates, boolean bigAmounts, boolean minimal,
            List<Integer> breakAfter, boolean totalsOnNewPage, List<String> tags) {}

    private static final float QTY_X = 300;
    private static final float PRICE_X = 360;
    private static final float VAT_X = 435;
    private static final float AMOUNT_X = 490;

    private InvoiceWriter() {}

    static DatasetGenerator.Generated write(Spec spec, Random random, long seed) {
        Layout layout = spec.layout();
        PdfCanvas canvas = new PdfCanvas();

        int issuerIndex = random.nextInt(DatasetCatalog.COMPANIES.size());
        int recipientIndex = (issuerIndex + 1 + random.nextInt(DatasetCatalog.COMPANIES.size() - 1))
                % DatasetCatalog.COMPANIES.size();
        String issuerName = DatasetCatalog.COMPANIES.get(issuerIndex);
        String recipientName = DatasetCatalog.COMPANIES.get(recipientIndex);
        Address issuerAddress = DatasetCatalog.pick(random, DatasetCatalog.ADDRESSES);
        Address recipientAddress = DatasetCatalog.pick(random, DatasetCatalog.ADDRESSES);
        String issuerTaxId = TaxIds.cif(random);
        if (spec.seeded() == Seeded.BAD_ISSUER_TAX_ID) {
            issuerTaxId = TaxIds.withWrongControl(issuerTaxId);
        }
        String recipientTaxId = TaxIds.cif(random);
        int sequence = 100 + random.nextInt(900);
        String number;
        String series;
        switch (layout) {
            case A -> {
                number = "2026/0" + sequence;
                series = "A";
            }
            case B -> {
                number = "FV-2026-0" + sequence;
                series = "B";
            }
            default -> {
                number = spec.minimal() ? "2026-0" + sequence : "0" + sequence;
                series = spec.minimal() ? null : "2026";
            }
        }
        LocalDate issueDate = LocalDate.of(2026, 1 + random.nextInt(10), 1 + random.nextInt(28));
        LocalDate dueDate = spec.minimal() ? null
                : spec.seeded() == Seeded.DUE_BEFORE_ISSUE ? issueDate.minusDays(15) : issueDate.plusDays(30);
        String paymentMethod = spec.minimal() ? null : DatasetCatalog.pick(random, DatasetCatalog.PAYMENT_METHODS);

        // Líneas: importe = cantidad × precio, redondeado a céntimos.
        List<LineData> lines = new ArrayList<>();
        for (int i = 0; i < spec.lines(); i++) {
            String description;
            int minCents;
            int maxCents;
            if (spec.services()) {
                description = DatasetCatalog.SERVICES.get(i % DatasetCatalog.SERVICES.size());
                minCents = 30000;
                maxCents = 90000;
            } else {
                DatasetCatalog.Product product = DatasetCatalog.pick(random, DatasetCatalog.PRODUCTS);
                description = product.description();
                minCents = spec.bigAmounts() ? 95000 : product.minCents();
                maxCents = spec.bigAmounts() ? 260000 : product.maxCents();
            }
            BigDecimal quantity = BigDecimal.valueOf(spec.services() ? 1 : 1 + random.nextInt(spec.bigAmounts()
                    ? 9 : 20));
            BigDecimal price = BigDecimal.valueOf(minCents + random.nextInt(maxCents - minCents + 1), 2);
            int rate = spec.rates().get(i % spec.rates().size());
            lines.add(new LineData(description, quantity, price, Formats.cents(quantity.multiply(price)), rate));
        }
        BigDecimal linesSum = lines.stream().map(LineData::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal taxableBase = spec.seeded() == Seeded.LINES_OFF ? linesSum.add(new BigDecimal("5.00")) : linesSum;
        Map<Integer, BigDecimal> baseByRate = new LinkedHashMap<>();
        for (int rate : spec.rates()) {
            baseByRate.put(rate, BigDecimal.ZERO.setScale(2));
        }
        for (LineData line : lines) {
            baseByRate.merge(line.rate(), line.amount(), BigDecimal::add);
        }
        if (spec.seeded() == Seeded.LINES_OFF) {
            // Un único tipo: el desglose usa la base impresa.
            baseByRate.put(spec.rates().getFirst(), taxableBase);
        }
        BigDecimal vatSum = BigDecimal.ZERO;
        Map<Integer, BigDecimal> vatByRate = new LinkedHashMap<>();
        for (Map.Entry<Integer, BigDecimal> entry : baseByRate.entrySet()) {
            BigDecimal vat = Formats.cents(entry.getValue().multiply(BigDecimal.valueOf(entry.getKey()))
                    .movePointLeft(2));
            vatByRate.put(entry.getKey(), vat);
            vatSum = vatSum.add(vat);
        }
        BigDecimal irpfAmount = spec.irpf() == null ? null
                : Formats.cents(taxableBase.multiply(BigDecimal.valueOf(spec.irpf())).movePointLeft(2));
        BigDecimal total = taxableBase.add(vatSum).subtract(irpfAmount == null ? BigDecimal.ZERO : irpfAmount);
        if (spec.seeded() == Seeded.TOTAL_OFF) {
            total = total.add(new BigDecimal("10.00"));
        }

        // Dibujo y etiqueta.
        Fields fields = new Fields();
        canvas.title(PdfCanvas.LEFT, "FACTURA", 16);
        if (layout == Layout.C) {
            invoiceData(canvas, spec, fields, number, series, issueDate, dueDate);
            canvas.skip(1);
            canvas.boldLine(PdfCanvas.LEFT, "Emisor:");
            fields.issuer = party(canvas, layout, layout.issuerX, issuerName, issuerTaxId, issuerAddress);
        } else {
            fields.issuer = party(canvas, layout, layout.issuerX, issuerName, issuerTaxId, issuerAddress);
            canvas.skip(1);
            invoiceData(canvas, spec, fields, number, series, issueDate, dueDate);
        }
        canvas.skip(1);
        canvas.boldLine(layout == Layout.C ? PdfCanvas.LEFT : PdfCanvas.LEFT, layout.recipientHeading);
        fields.recipient = party(canvas, layout, layout == Layout.C ? layout.issuerX : PdfCanvas.LEFT,
                recipientName, recipientTaxId, recipientAddress);
        canvas.skip(1);

        boolean multiRate = spec.rates().size() > 1;
        tableHeader(canvas, layout, multiRate);
        List<InvoiceExtraction.Line> labelLines = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            LineData line = lines.get(i);
            canvas.ensureRows(1);
            String quantity = Formats.number(line.quantity());
            String price = Formats.money(line.unitPrice());
            String amount = Formats.money(line.amount());
            canvas.text(PdfCanvas.LEFT, line.description());
            canvas.text(QTY_X, quantity);
            canvas.text(PRICE_X, price + " €");
            if (multiRate) {
                canvas.text(VAT_X, line.rate() + " %");
            }
            canvas.text(AMOUNT_X, amount + " €");
            labelLines.add(new InvoiceExtraction.Line(canvas.field(line.description(), line.description()),
                    canvas.field(line.quantity(), quantity), canvas.field(line.unitPrice(), price),
                    canvas.field(line.amount(), amount)));
            canvas.nextRow();
            if (spec.breakAfter().contains(i + 1)) {
                canvas.newPage();
                tableHeader(canvas, layout, multiRate);
            }
        }
        if (spec.totalsOnNewPage()) {
            canvas.newPage();
        } else {
            canvas.skip(1);
        }

        canvas.ensureRows(4 + spec.rates().size() + (spec.irpf() == null ? 0 : 1));
        String baseText = Formats.money(taxableBase);
        canvas.line(PdfCanvas.LEFT, layout.baseLabel + ": " + baseText + " €");
        fields.taxableBase = canvas.field(taxableBase, baseText);
        // La fila se dibuja antes de crear el campo, pero el campo usa la página de la fila: es la misma.
        List<InvoiceExtraction.TaxEntry> taxes = new ArrayList<>();
        for (Map.Entry<Integer, BigDecimal> entry : baseByRate.entrySet()) {
            String rateText = entry.getKey() + " %";
            String base = Formats.money(entry.getValue());
            String vat = Formats.money(vatByRate.get(entry.getKey()));
            String row = switch (layout) {
                case A -> layout.vatLabel + " " + rateText + " sobre " + base + " €: " + vat + " €";
                case B -> layout.vatLabel + " " + rateText + " (base " + base + " €): " + vat + " €";
                case C -> layout.vatLabel + " " + rateText + " sobre " + base + " €: " + vat + " €";
            };
            canvas.line(PdfCanvas.LEFT, row);
            taxes.add(new InvoiceExtraction.TaxEntry(canvas.field(entry.getValue(), base),
                    canvas.field(BigDecimal.valueOf(entry.getKey()), rateText),
                    canvas.field(vatByRate.get(entry.getKey()), vat)));
        }
        InvoiceExtraction.Withholding withholding = new InvoiceExtraction.Withholding(ExtractedField.absent(),
                ExtractedField.absent(), ExtractedField.absent());
        if (spec.irpf() != null) {
            String rateText = spec.irpf() + " %";
            String amount = Formats.money(irpfAmount);
            canvas.line(PdfCanvas.LEFT, "Retención IRPF " + rateText + " sobre " + baseText + " €: -" + amount + " €");
            withholding = new InvoiceExtraction.Withholding(canvas.field(taxableBase, baseText),
                    canvas.field(BigDecimal.valueOf(spec.irpf()), rateText), canvas.field(irpfAmount, amount));
        }
        String totalText = Formats.money(total);
        String totalLabel = switch (layout) {
            case A -> "TOTAL FACTURA: ";
            case B -> "Total: ";
            case C -> "Importe total: ";
        };
        canvas.boldLine(PdfCanvas.LEFT, totalLabel + totalText + " €");
        fields.total = canvas.field(total, totalText);
        canvas.skip(1);
        if (paymentMethod != null) {
            canvas.line(PdfCanvas.LEFT, layout.paymentPrefix + paymentMethod);
            fields.paymentMethod = canvas.field(paymentMethod, paymentMethod);
        }
        canvas.line(PdfCanvas.LEFT, layout.currencyPrefix + "EUR");
        fields.currency = canvas.field("EUR", "EUR");

        byte[] nativePdf = canvas.finish(spec.id(), seed, true);
        InvoiceExtraction extraction = new InvoiceExtraction(fields.number, fields.series, fields.issueDate,
                fields.dueDate, fields.taxableBase, fields.total, fields.currency, fields.paymentMethod, fields.issuer,
                fields.recipient, labelLines, taxes, withholding, List.of(), Optional.empty());
        List<ExpectedFinding> findings = switch (spec.seeded()) {
            case BAD_ISSUER_TAX_ID -> List.of(new ExpectedFinding(FindingCode.NIF_INVALIDO, "issuer.taxId"));
            case TOTAL_OFF -> List.of(new ExpectedFinding(FindingCode.TOTAL_INCOHERENTE, "total"));
            case DUE_BEFORE_ISSUE -> List.of(
                    new ExpectedFinding(FindingCode.VENCIMIENTO_ANTERIOR_A_EMISION, "dueDate"));
            case LINES_OFF -> List.of(new ExpectedFinding(FindingCode.SUMA_LINEAS_INCOHERENTE, "taxableBase"));
            default -> List.of();
        };
        int pages = DatasetGenerator.pageCount(nativePdf);
        DatasetLabel label = new DatasetLabel(spec.id(), DocumentType.INVOICE, pages, spec.scanned(),
                layout.name(), spec.tags(), findings.isEmpty() ? ExpectedDecision.VALID : ExpectedDecision.NEEDS_REVIEW,
                findings, Optional.of(extraction));
        return new DatasetGenerator.Generated(spec.id(), spec.pilot(), nativePdf, label);
    }

    private static void invoiceData(PdfCanvas canvas, Spec spec, Fields fields, String number, String series,
            LocalDate issueDate, LocalDate dueDate) {
        Layout layout = spec.layout();
        canvas.line(PdfCanvas.LEFT, layout.numberLabel + ": " + number);
        fields.number = canvas.field(number, number);
        if (series != null) {
            canvas.line(PdfCanvas.LEFT, "Serie: " + series);
            fields.series = canvas.field(series, "Serie: " + series);
        }
        String issue = date(spec, issueDate);
        canvas.line(PdfCanvas.LEFT, (layout == Layout.B ? "Fecha: " : "Fecha de emisión: ") + issue);
        fields.issueDate = canvas.field(issueDate, issue);
        if (dueDate != null) {
            String due = date(spec, dueDate);
            canvas.line(PdfCanvas.LEFT, (layout == Layout.B ? "Vencimiento: " : "Fecha de vencimiento: ") + due);
            fields.dueDate = canvas.field(dueDate, due);
        }
    }

    private static String date(Spec spec, LocalDate date) {
        return spec.longDates() ? Formats.longDate(date) : Formats.date(date, spec.layout().datePattern);
    }

    /** Bloque de una parte: nombre en negrita, identificador fiscal y dirección en dos líneas. */
    private static InvoiceExtraction.Party party(PdfCanvas canvas, Layout layout, float x, String name, String taxId,
            Address address) {
        canvas.ensureRows(4);
        canvas.boldLine(x, name);
        ExtractedField<String> nameField = canvas.field(name, name);
        canvas.line(x, layout.taxIdLabel + ": " + taxId);
        ExtractedField<String> taxIdField = canvas.field(taxId, taxId);
        canvas.line(x, address.street());
        canvas.line(x, address.city());
        return new InvoiceExtraction.Party(nameField, taxIdField, canvas.field(address.value(), address.quote()));
    }

    private static void tableHeader(PdfCanvas canvas, Layout layout, boolean multiRate) {
        canvas.ensureRows(2);
        canvas.text(PdfCanvas.LEFT, layout.descriptionHeader);
        canvas.text(QTY_X, layout.quantityHeader);
        canvas.text(PRICE_X, layout.priceHeader);
        if (multiRate) {
            canvas.text(VAT_X, "IVA");
        }
        canvas.text(AMOUNT_X, layout.amountHeader);
        canvas.nextRow();
        canvas.rule(PdfCanvas.LEFT, 545);
    }

    private record LineData(String description, BigDecimal quantity, BigDecimal unitPrice, BigDecimal amount,
            int rate) {}

    /** Campos de cabecera de la etiqueta, en construcción. */
    private static final class Fields {
        ExtractedField<String> number = ExtractedField.absent();
        ExtractedField<String> series = ExtractedField.absent();
        ExtractedField<LocalDate> issueDate = ExtractedField.absent();
        ExtractedField<LocalDate> dueDate = ExtractedField.absent();
        ExtractedField<BigDecimal> taxableBase = ExtractedField.absent();
        ExtractedField<BigDecimal> total = ExtractedField.absent();
        ExtractedField<String> currency = ExtractedField.absent();
        ExtractedField<String> paymentMethod = ExtractedField.absent();
        InvoiceExtraction.Party issuer;
        InvoiceExtraction.Party recipient;
    }
}
