package com.docintel.evaluation.dataset;

import com.docintel.evaluation.DatasetLabel;
import com.docintel.evaluation.ExpectedDecision;
import com.docintel.evaluation.dataset.DatasetCatalog.Address;
import com.docintel.extraction.DocumentType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/** Dibuja los documentos no soportados: un presupuesto, un contrato de arrendamiento y una carta de recordatorio. */
final class UnsupportedWriter {

    /** Clase de documento no soportado. */
    enum Kind { QUOTE, LEASE, REMINDER }

    record Spec(String id, Layout layout, Kind kind, boolean scanned, List<String> tags) {}

    private UnsupportedWriter() {}

    static DatasetGenerator.Generated write(Spec spec, Random random, long seed) {
        PdfCanvas canvas = new PdfCanvas();
        String company = DatasetCatalog.pick(random, DatasetCatalog.COMPANIES);
        String other = DatasetCatalog.COMPANIES.get((DatasetCatalog.COMPANIES.indexOf(company) + 3)
                % DatasetCatalog.COMPANIES.size());
        Address address = DatasetCatalog.pick(random, DatasetCatalog.ADDRESSES);
        LocalDate date = LocalDate.of(2026, 1 + random.nextInt(10), 1 + random.nextInt(28));
        String dateText = Formats.date(date, spec.layout().datePattern);
        switch (spec.kind()) {
            case QUOTE -> quote(canvas, spec, random, company, other, address, dateText);
            case LEASE -> lease(canvas, random, company, other, address, dateText);
            case REMINDER -> reminder(canvas, random, company, other, address, dateText);
        }
        byte[] nativePdf = canvas.finish(spec.id(), seed, spec.kind() != Kind.REMINDER);
        DatasetLabel label = new DatasetLabel(spec.id(), DocumentType.UNSUPPORTED,
                DatasetGenerator.pageCount(nativePdf), spec.scanned(), spec.layout().name(), spec.tags(),
                ExpectedDecision.UNSUPPORTED, List.of(), Optional.empty());
        return new DatasetGenerator.Generated(spec.id(), false, nativePdf, label);
    }

    /** Presupuesto: se parece a una factura, pero no lo es. */
    private static void quote(PdfCanvas canvas, Spec spec, Random random, String company, String client,
            Address address, String dateText) {
        canvas.title(PdfCanvas.LEFT, "PRESUPUESTO", 16);
        canvas.boldLine(PdfCanvas.LEFT, company);
        canvas.line(PdfCanvas.LEFT, spec.layout().taxIdLabel + ": " + TaxIds.cif(random));
        canvas.line(PdfCanvas.LEFT, address.street());
        canvas.line(PdfCanvas.LEFT, address.city());
        canvas.skip(1);
        canvas.line(PdfCanvas.LEFT, "Presupuesto nº: P-2026/0" + (10 + random.nextInt(90)));
        canvas.line(PdfCanvas.LEFT, "Fecha: " + dateText);
        canvas.line(PdfCanvas.LEFT, "Validez de la oferta: 30 días");
        canvas.skip(1);
        canvas.boldLine(PdfCanvas.LEFT, "Para:");
        canvas.line(PdfCanvas.LEFT, client);
        canvas.skip(1);
        canvas.text(PdfCanvas.LEFT, "Concepto");
        canvas.text(300, "Cantidad");
        canvas.text(360, "Precio");
        canvas.text(490, "Importe");
        canvas.nextRow();
        canvas.rule(PdfCanvas.LEFT, 545);
        BigDecimal base = BigDecimal.ZERO;
        for (int i = 0; i < 3; i++) {
            DatasetCatalog.Product product = DatasetCatalog.pick(random, DatasetCatalog.PRODUCTS);
            BigDecimal quantity = BigDecimal.valueOf(1 + random.nextInt(10));
            BigDecimal price = BigDecimal.valueOf(product.minCents(), 2);
            BigDecimal amount = Formats.cents(quantity.multiply(price));
            base = base.add(amount);
            canvas.text(PdfCanvas.LEFT, product.description());
            canvas.text(300, Formats.number(quantity));
            canvas.text(360, Formats.money(price) + " €");
            canvas.text(490, Formats.money(amount) + " €");
            canvas.nextRow();
        }
        canvas.skip(1);
        BigDecimal vat = Formats.cents(base.multiply(new BigDecimal("0.21")));
        canvas.line(PdfCanvas.LEFT, "Base imponible: " + Formats.money(base) + " €");
        canvas.line(PdfCanvas.LEFT, "IVA 21 %: " + Formats.money(vat) + " €");
        canvas.boldLine(PdfCanvas.LEFT, "Total presupuesto: " + Formats.money(base.add(vat)) + " €");
        canvas.skip(1);
        canvas.line(PdfCanvas.LEFT, "Presupuesto pendiente de aceptación. Los precios pueden variar tras su validez.");
        canvas.line(PdfCanvas.LEFT, "Para aceptarlo, devuélvalo firmado por correo electrónico.");
    }

    /** Contrato de arrendamiento de dos páginas. */
    private static void lease(PdfCanvas canvas, Random random, String landlord, String tenant, Address address,
            String dateText) {
        String rent = Formats.money(BigDecimal.valueOf(60000 + random.nextInt(90000), 2));
        canvas.title(PdfCanvas.LEFT, "CONTRATO DE ARRENDAMIENTO DE LOCAL COMERCIAL", 13);
        canvas.paragraph(PdfCanvas.LEFT, 495, "En la fecha " + dateText + ", de una parte " + landlord
                + ", en adelante la parte arrendadora, y de otra parte " + tenant
                + ", en adelante la parte arrendataria, reconociéndose capacidad suficiente para este acto,");
        canvas.skip(1);
        canvas.boldLine(PdfCanvas.LEFT, "EXPONEN");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Primero. Que la parte arrendadora es titular del local situado en "
                + address.street() + " " + address.city() + ", con una superficie útil aproximada de "
                + (60 + random.nextInt(140)) + " metros cuadrados.");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Segundo. Que la parte arrendataria desea arrendar dicho local para"
                + " destinarlo a su actividad comercial, y que ambas partes acuerdan las siguientes cláusulas.");
        canvas.skip(1);
        canvas.boldLine(PdfCanvas.LEFT, "CLÁUSULAS");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Primera. Duración. El contrato tendrá una duración de cinco años a"
                + " contar desde la firma, prorrogable por periodos anuales salvo aviso con dos meses de antelación.");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Segunda. Renta. La renta mensual será de " + rent
                + " euros, que se abonará dentro de los cinco primeros días de cada mes mediante transferencia.");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Tercera. Fianza. A la firma, la parte arrendataria entrega el"
                + " importe de dos mensualidades en concepto de fianza, que se devolverá al terminar el contrato.");
        canvas.newPage();
        canvas.paragraph(PdfCanvas.LEFT, 495, "Cuarta. Obras. La parte arrendataria no podrá realizar obras que"
                + " modifiquen la estructura del local sin el consentimiento por escrito de la parte arrendadora.");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Quinta. Gastos. Los gastos de comunidad y el impuesto de bienes"
                + " inmuebles serán por cuenta de la parte arrendadora; los suministros, de la arrendataria.");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Sexta. Actualización. La renta se actualizará cada año conforme al"
                + " índice que acuerden las partes, comunicándolo con un mes de antelación.");
        canvas.skip(2);
        canvas.line(PdfCanvas.LEFT, "Y en prueba de conformidad, firman el presente contrato por duplicado.");
        canvas.skip(2);
        canvas.text(PdfCanvas.LEFT, "La parte arrendadora");
        canvas.text(320, "La parte arrendataria");
        canvas.nextRow();
    }

    /** Carta de recordatorio de pago, sin importes desglosados. */
    private static void reminder(PdfCanvas canvas, Random random, String company, String client, Address address,
            String dateText) {
        canvas.boldLine(PdfCanvas.LEFT, company);
        canvas.line(PdfCanvas.LEFT, address.street());
        canvas.line(PdfCanvas.LEFT, address.city());
        canvas.skip(2);
        canvas.line(330, client);
        canvas.line(330, "A la atención del departamento de administración");
        canvas.skip(2);
        canvas.line(PdfCanvas.LEFT, "Fecha: " + dateText);
        canvas.boldLine(PdfCanvas.LEFT, "Asunto: Recordatorio de pago");
        canvas.skip(1);
        canvas.line(PdfCanvas.LEFT, "Estimados señores:");
        canvas.skip(1);
        canvas.paragraph(PdfCanvas.LEFT, 495, "Les escribimos para recordarles que, según nuestros registros, tienen"
                + " pendiente el pago de varias facturas emitidas durante el último trimestre, cuyo plazo de pago ya"
                + " ha vencido.");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Les rogamos que revisen su situación y que realicen el pago a la mayor"
                + " brevedad. Si ya lo han hecho, les pedimos disculpas por las molestias y que ignoren esta carta.");
        canvas.paragraph(PdfCanvas.LEFT, 495, "Para cualquier aclaración pueden ponerse en contacto con nuestro"
                + " departamento de administración en horario de oficina.");
        canvas.skip(2);
        canvas.line(PdfCanvas.LEFT, "Atentamente,");
        canvas.skip(2);
        canvas.line(PdfCanvas.LEFT, DatasetCatalog.pick(random, DatasetCatalog.PEOPLE));
        canvas.line(PdfCanvas.LEFT, "Departamento de administración");
    }
}
