package com.docintel.evaluation.dataset;

/**
 * Las tres maquetaciones del dataset: cambian la posición de los bloques, los rótulos y el formato de las fechas.
 */
enum Layout {
    A("Nº factura", "NIF", "dd/MM/yyyy", "Base imponible", "IVA", "Cliente:", "Moneda: ", "Forma de pago: ",
            "Concepto", "Cantidad", "Precio", "Importe", 50),
    B("Factura nº", "CIF", "dd-MM-yyyy", "Base", "IVA", "Facturar a:", "Divisa: ", "Pago: ",
            "Descripción", "Uds.", "Precio unit.", "Total", 320),
    C("Número", "N.I.F.", "dd.MM.yyyy", "Base imponible", "Cuota IVA", "Destinatario:", "Importes en ",
            "Forma de pago: ", "Artículo", "Cant.", "P. unitario", "Importe", 60);

    final String numberLabel;
    final String taxIdLabel;
    final String datePattern;
    final String baseLabel;
    final String vatLabel;
    final String recipientHeading;
    final String currencyPrefix;
    final String paymentPrefix;
    final String descriptionHeader;
    final String quantityHeader;
    final String priceHeader;
    final String amountHeader;
    /** Posición horizontal del bloque del emisor o del proveedor. */
    final float issuerX;

    Layout(String numberLabel, String taxIdLabel, String datePattern, String baseLabel, String vatLabel,
            String recipientHeading, String currencyPrefix, String paymentPrefix, String descriptionHeader,
            String quantityHeader, String priceHeader, String amountHeader, float issuerX) {
        this.numberLabel = numberLabel;
        this.taxIdLabel = taxIdLabel;
        this.datePattern = datePattern;
        this.baseLabel = baseLabel;
        this.vatLabel = vatLabel;
        this.recipientHeading = recipientHeading;
        this.currencyPrefix = currencyPrefix;
        this.paymentPrefix = paymentPrefix;
        this.descriptionHeader = descriptionHeader;
        this.quantityHeader = quantityHeader;
        this.priceHeader = priceHeader;
        this.amountHeader = amountHeader;
        this.issuerX = issuerX;
    }
}
