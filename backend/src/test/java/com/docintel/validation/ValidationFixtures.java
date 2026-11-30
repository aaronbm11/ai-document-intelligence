package com.docintel.validation;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.node.ObjectNode;

/**
 * Prepara casos de validación a partir de las fixtures brutas: se modifica la salida bruta, se pasa por el
 * extractor falso (normalizador real) y se valida. Salvo que se indique otro texto, el texto por página se construye
 * con todas las citas, de modo que cada campo con cita queda respaldado.
 */
final class ValidationFixtures {

    private ValidationFixtures() {}

    /** Factura coherente F-2026/001: líneas 100,00 y 50,00, base 150,00, IVA (150,00, 21 %, 31,50), total 181,50. */
    static ObjectNode invoice() {
        return RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
    }

    /** Albarán ALB-0457 no valorado y válido. */
    static ObjectNode deliveryNote() {
        return RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457);
    }

    static ValidationReport validateInvoice(ObjectNode raw) {
        return validateInvoice(raw, RawFixtures.pagesFromQuotes(raw));
    }

    static ValidationReport validateInvoice(ObjectNode raw, Map<Integer, String> pageTexts) {
        var invoice = (InvoiceExtraction) new FakeDocumentExtractor(raw).extract(DocumentType.INVOICE, pageTexts);
        return new InvoiceValidator().validate(invoice, pageTexts);
    }

    static ValidationReport validateDeliveryNote(ObjectNode raw) {
        return validateDeliveryNote(raw, RawFixtures.pagesFromQuotes(raw));
    }

    static ValidationReport validateDeliveryNote(ObjectNode raw, Map<Integer, String> pageTexts) {
        var note = (DeliveryNoteExtraction)
                new FakeDocumentExtractor(raw).extract(DocumentType.DELIVERY_NOTE, pageTexts);
        return new DeliveryNoteValidator().validate(note, pageTexts);
    }

    static List<Finding> findingsAt(ValidationReport report, String path) {
        return report.findings().stream().filter(f -> f.path().equals(path)).toList();
    }

    static List<FindingCode> codes(ValidationReport report) {
        return report.findings().stream().map(Finding::code).toList();
    }
}
