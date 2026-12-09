package com.docintel.evaluation.dataset;

import com.docintel.evaluation.DatasetLabel;
import com.docintel.evaluation.ExpectedDecision;
import com.docintel.evaluation.ExpectedFinding;
import com.docintel.evaluation.dataset.DatasetCatalog.Address;
import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.validation.FindingCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/** Dibuja un albarán y construye su etiqueta a partir de los mismos datos. */
final class DeliveryNoteWriter {

    /**
     * Descripción de un albarán del dataset.
     *
     * @param valued si las líneas llevan precio e importe (y el albarán, total)
     * @param logistics si lleva pedido, factura relacionada, transportista, bultos y peso
     * @param breakAfter posiciones de línea (desde 1) tras las que se empieza página nueva
     */
    record Spec(String id, Layout layout, int lines, boolean valued, boolean signed, boolean logistics,
            boolean scanned, boolean pilot, Seeded seeded, List<Integer> breakAfter, List<String> tags) {}

    private static final float CODE_X = 50;
    private static final float DESCRIPTION_X = 115;
    private static final float QTY_X = 320;
    private static final float UNIT_X = 370;
    private static final float PRICE_X = 425;
    private static final float AMOUNT_X = 490;

    private DeliveryNoteWriter() {}

    static DatasetGenerator.Generated write(Spec spec, Random random, long seed) {
        Layout layout = spec.layout();
        PdfCanvas canvas = new PdfCanvas();

        int supplierIndex = random.nextInt(DatasetCatalog.COMPANIES.size());
        int customerIndex = (supplierIndex + 1 + random.nextInt(DatasetCatalog.COMPANIES.size() - 1))
                % DatasetCatalog.COMPANIES.size();
        String supplierName = DatasetCatalog.COMPANIES.get(supplierIndex);
        String customerName = DatasetCatalog.COMPANIES.get(customerIndex);
        Address supplierAddress = DatasetCatalog.pick(random, DatasetCatalog.ADDRESSES);
        Address deliveryAddress = DatasetCatalog.pick(random, DatasetCatalog.ADDRESSES);
        String supplierTaxId = TaxIds.cif(random);
        String customerTaxId = TaxIds.cif(random);
        int sequence = 100 + random.nextInt(900);
        String number = switch (layout) {
            case A -> "ALB-2026-0" + sequence;
            case B -> "AL/26/0" + sequence;
            case C -> "E-2026-" + (1000 + sequence);
        };
        LocalDate date = LocalDate.of(2026, 1 + random.nextInt(10), 1 + random.nextInt(28));

        List<LineData> lines = new ArrayList<>();
        for (int i = 0; i < spec.lines(); i++) {
            DatasetCatalog.Product product = DatasetCatalog.pick(random, DatasetCatalog.PRODUCTS);
            BigDecimal quantity = product.unit().equals("m")
                    ? BigDecimal.valueOf(5 + random.nextInt(60), 0).add(random.nextBoolean()
                            ? new BigDecimal("0.5") : BigDecimal.ZERO)
                    : BigDecimal.valueOf(1 + random.nextInt(24));
            if (spec.seeded() == Seeded.ZERO_QUANTITY && i == 1) {
                quantity = BigDecimal.ZERO;
            }
            BigDecimal price = BigDecimal.valueOf(product.minCents()
                    + random.nextInt(product.maxCents() - product.minCents() + 1), 2);
            lines.add(new LineData(product.code() + "-" + (10 + random.nextInt(90)), product.description(), quantity,
                    product.unit(), price, Formats.cents(quantity.multiply(price))));
        }
        BigDecimal total = lines.stream().map(LineData::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (spec.seeded() == Seeded.VALUED_TOTAL_OFF) {
            total = total.add(new BigDecimal("15.00"));
        }

        String title = switch (layout) {
            case A -> "ALBARÁN DE ENTREGA";
            case B -> "Albarán";
            case C -> "ALBARÁN";
        };
        canvas.title(PdfCanvas.LEFT, title, 16);

        // Proveedor.
        canvas.ensureRows(5);
        if (layout == Layout.B) {
            canvas.boldLine(layout.issuerX, "Proveedor:");
        }
        canvas.boldLine(layout.issuerX, supplierName);
        ExtractedField<String> supplierNameField = canvas.field(supplierName, supplierName);
        canvas.line(layout.issuerX, layout.taxIdLabel + ": " + supplierTaxId);
        ExtractedField<String> supplierTaxIdField = canvas.field(supplierTaxId, supplierTaxId);
        canvas.line(layout.issuerX, supplierAddress.street());
        canvas.line(layout.issuerX, supplierAddress.city());
        canvas.skip(1);

        // Datos del albarán.
        String numberLabel = switch (layout) {
            case A -> "Nº albarán: ";
            case B -> "Albarán nº: ";
            case C -> "Número de albarán: ";
        };
        canvas.line(PdfCanvas.LEFT, numberLabel + number);
        ExtractedField<String> numberField = canvas.field(number, number);
        String dateText = Formats.date(date, layout.datePattern);
        canvas.line(PdfCanvas.LEFT, "Fecha: " + dateText);
        ExtractedField<LocalDate> dateField = canvas.field(date, dateText);
        canvas.skip(1);

        // Cliente.
        canvas.ensureRows(3);
        canvas.boldLine(PdfCanvas.LEFT, "Cliente:");
        canvas.line(PdfCanvas.LEFT, customerName);
        ExtractedField<String> customerNameField = canvas.field(customerName, customerName);
        canvas.line(PdfCanvas.LEFT, layout.taxIdLabel + ": " + customerTaxId);
        ExtractedField<String> customerTaxIdField = canvas.field(customerTaxId, customerTaxId);
        canvas.skip(1);

        // Dirección de entrega en dos líneas.
        canvas.ensureRows(3);
        String deliveryHeading = switch (layout) {
            case A -> "Dirección de entrega:";
            case B -> "Entregar en:";
            case C -> "Destino:";
        };
        canvas.boldLine(PdfCanvas.LEFT, deliveryHeading);
        canvas.line(PdfCanvas.LEFT, deliveryAddress.street());
        canvas.line(PdfCanvas.LEFT, deliveryAddress.city());
        ExtractedField<String> deliveryField = canvas.field(deliveryAddress.value(), deliveryAddress.quote());
        canvas.skip(1);

        ExtractedField<String> orderField = ExtractedField.absent();
        ExtractedField<String> invoiceField = ExtractedField.absent();
        ExtractedField<String> carrierField = ExtractedField.absent();
        ExtractedField<Integer> packagesField = ExtractedField.absent();
        ExtractedField<BigDecimal> weightField = ExtractedField.absent();
        ExtractedField<String> weightUnitField = ExtractedField.absent();
        if (spec.logistics()) {
            canvas.ensureRows(6);
            String order = "PED-2026-" + (100 + random.nextInt(900));
            canvas.line(PdfCanvas.LEFT, "Su pedido: " + order);
            orderField = canvas.field(order, order);
            String invoice = "FV-2026-0" + (100 + random.nextInt(900));
            canvas.line(PdfCanvas.LEFT, "Factura relacionada: " + invoice);
            invoiceField = canvas.field(invoice, invoice);
            String carrier = DatasetCatalog.pick(random, DatasetCatalog.CARRIERS);
            canvas.line(PdfCanvas.LEFT, "Transportista: " + carrier);
            carrierField = canvas.field(carrier, carrier);
            int packages = 2 + random.nextInt(8);
            canvas.line(PdfCanvas.LEFT, "Bultos: " + packages);
            packagesField = canvas.field(packages, "Bultos: " + packages);
            BigDecimal weight = BigDecimal.valueOf(100 + random.nextInt(4000), 1);
            String weightText = Formats.number(weight);
            canvas.line(PdfCanvas.LEFT, "Peso total: " + weightText + " kg");
            weightField = canvas.field(weight, weightText);
            weightUnitField = canvas.field("kg", weightText + " kg");
            canvas.skip(1);
        }

        tableHeader(canvas, spec.valued());
        List<DeliveryNoteExtraction.Line> labelLines = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            LineData line = lines.get(i);
            canvas.ensureRows(1);
            String quantity = Formats.number(line.quantity());
            canvas.text(CODE_X, line.code());
            canvas.text(DESCRIPTION_X, line.description());
            canvas.text(QTY_X, quantity);
            canvas.text(UNIT_X, line.unit());
            ExtractedField<BigDecimal> priceField = ExtractedField.absent();
            ExtractedField<BigDecimal> amountField = ExtractedField.absent();
            if (spec.valued()) {
                String price = Formats.money(line.unitPrice());
                String amount = Formats.money(line.amount());
                canvas.text(PRICE_X, price + " €");
                canvas.text(AMOUNT_X, amount + " €");
                priceField = canvas.field(line.unitPrice(), price);
                amountField = canvas.field(line.amount(), amount);
            }
            labelLines.add(new DeliveryNoteExtraction.Line(canvas.field(line.code(), line.code()),
                    canvas.field(line.description(), line.description()), canvas.field(line.quantity(), quantity),
                    canvas.field(line.unit(), line.unit()), priceField, amountField));
            canvas.nextRow();
            if (spec.breakAfter().contains(i + 1)) {
                canvas.newPage();
                tableHeader(canvas, spec.valued());
            }
        }
        canvas.skip(1);

        ExtractedField<BigDecimal> totalField = ExtractedField.absent();
        ExtractedField<String> currencyField = ExtractedField.absent();
        canvas.ensureRows(6);
        if (spec.valued()) {
            String totalText = Formats.money(total);
            canvas.boldLine(PdfCanvas.LEFT, "Total: " + totalText + " €");
            totalField = canvas.field(total, totalText);
            canvas.line(PdfCanvas.LEFT, "Moneda: EUR");
            currencyField = canvas.field("EUR", "EUR");
            canvas.skip(1);
        }
        ExtractedField<Boolean> signatureField = ExtractedField.absent();
        if (spec.signed()) {
            String signer = DatasetCatalog.pick(random, DatasetCatalog.PEOPLE);
            String signature = "Recibí conforme: " + signer;
            canvas.line(PdfCanvas.LEFT, signature);
            canvas.line(PdfCanvas.LEFT, "Fecha de recepción: " + dateText);
            signatureField = canvas.field(Boolean.TRUE, signature);
        } else {
            canvas.line(PdfCanvas.LEFT, "Firma del receptor: ______________________");
        }

        byte[] nativePdf = canvas.finish(spec.id(), seed, true);
        DeliveryNoteExtraction extraction = new DeliveryNoteExtraction(numberField, dateField, deliveryField,
                orderField, invoiceField, carrierField, packagesField, weightField, weightUnitField, signatureField,
                totalField, currencyField, new DeliveryNoteExtraction.Party(supplierNameField, supplierTaxIdField),
                new DeliveryNoteExtraction.Party(customerNameField, customerTaxIdField), labelLines, List.of(),
                Optional.empty());
        List<ExpectedFinding> findings = switch (spec.seeded()) {
            case ZERO_QUANTITY -> List.of(new ExpectedFinding(FindingCode.CANTIDAD_NO_POSITIVA, "lines[1].quantity"));
            case VALUED_TOTAL_OFF -> List.of(new ExpectedFinding(FindingCode.SUMA_LINEAS_INCOHERENTE, "total"));
            default -> List.of();
        };
        DatasetLabel label = new DatasetLabel(spec.id(), DocumentType.DELIVERY_NOTE,
                DatasetGenerator.pageCount(nativePdf), spec.scanned(), layout.name(), spec.tags(),
                findings.isEmpty() ? ExpectedDecision.VALID : ExpectedDecision.NEEDS_REVIEW, findings,
                Optional.of(extraction));
        return new DatasetGenerator.Generated(spec.id(), spec.pilot(), nativePdf, label);
    }

    private static void tableHeader(PdfCanvas canvas, boolean valued) {
        canvas.ensureRows(2);
        canvas.text(CODE_X, "Código");
        canvas.text(DESCRIPTION_X, "Descripción");
        canvas.text(QTY_X, "Cantidad");
        canvas.text(UNIT_X, "Unidad");
        if (valued) {
            canvas.text(PRICE_X, "Precio");
            canvas.text(AMOUNT_X, "Importe");
        }
        canvas.nextRow();
        canvas.rule(PdfCanvas.LEFT, 545);
    }

    private record LineData(String code, String description, BigDecimal quantity, String unit, BigDecimal unitPrice,
            BigDecimal amount) {}
}
