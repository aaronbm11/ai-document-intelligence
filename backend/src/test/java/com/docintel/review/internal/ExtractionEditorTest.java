package com.docintel.review.internal;

import static com.docintel.review.ChangeOperation.ADD;
import static com.docintel.review.ChangeOperation.REMOVE;
import static com.docintel.review.ChangeOperation.SET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.FormatIssue;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import com.docintel.review.AppliedChange;
import com.docintel.review.Change;
import com.docintel.review.ReviewError;
import com.docintel.review.ReviewErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.ObjectNode;

/** Operaciones y formatos de {@link ExtractionEditor}. Los escenarios de la spec están en {@code ReviewServiceTest}. */
class ExtractionEditorTest {

    private static ObjectNode rawInvoice() {
        return RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
    }

    private static ExtractionResult normalize(DocumentType type, ObjectNode raw) {
        return new FakeDocumentExtractor(raw).extract(type, Map.of(1, "texto"));
    }

    private static ExtractionEditor invoiceEditor() {
        return new ExtractionEditor(normalize(DocumentType.INVOICE, rawInvoice()));
    }

    private static ExtractionEditor noteEditor() {
        return new ExtractionEditor(normalize(DocumentType.DELIVERY_NOTE,
                RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457)));
    }

    private static InvoiceExtraction invoice(ExtractionEditor editor) {
        return (InvoiceExtraction) editor.extraction();
    }

    private static List<AppliedChange> applied(ExtractionEditor editor, Change... changes) {
        ExtractionEditor.Outcome outcome = editor.apply(List.of(changes));
        assertThat(outcome.errors()).isEmpty();
        return outcome.applied();
    }

    private static void assertError(ExtractionEditor editor, Change change, String field, ReviewErrorCode code) {
        ExtractionResult before = editor.extraction();

        ExtractionEditor.Outcome outcome = editor.apply(List.of(change));

        assertThat(outcome.errors()).as(change.toString()).containsExactly(new ReviewError(field, code));
        assertThat(outcome.applied()).isEmpty();
        assertThat(editor.extraction()).isEqualTo(before);
        assertThat(editor.correctedPaths()).isEmpty();
    }

    @Test
    void setCambiaSoloSuCampo() {
        ExtractionEditor editor = invoiceEditor();
        InvoiceExtraction before = invoice(editor);

        List<AppliedChange> applied = applied(editor, new Change(SET, "issuer.name", "Talleres"));

        assertThat(applied).containsExactly(
                new AppliedChange(SET, "issuer.name", "Suministros Levante SL", "Talleres", null));
        InvoiceExtraction after = invoice(editor);
        assertThat(after.issuer().name()).isEqualTo(new ExtractedField<>("Talleres", null, null));
        assertThat(after.issuer().taxId()).isEqualTo(before.issuer().taxId());
        assertThat(after.recipient()).isEqualTo(before.recipient());
        assertThat(after.lines()).isEqualTo(before.lines());
        assertThat(before.issuer().name().value()).isEqualTo("Suministros Levante SL");
        assertThat(editor.correctedPaths()).containsExactly("issuer.name");
    }

    @Test
    void setNuloDejaElCampoAusente() {
        ExtractionEditor editor = invoiceEditor();

        List<AppliedChange> applied = applied(editor, new Change(SET, "lines[1].amount", null));

        assertThat(applied).containsExactly(new AppliedChange(SET, "lines[1].amount", "50.00", null, null));
        assertThat(invoice(editor).lines().get(1).amount()).isEqualTo(ExtractedField.absent());
        assertThat(invoice(editor).lines().get(0).amount().isPresent()).isTrue();
        assertThat(editor.correctedPaths()).containsExactly("lines[1].amount");
    }

    @Test
    void cadaCampoRecibeSuTipo() {
        ExtractionEditor invoice = invoiceEditor();
        ExtractionEditor note = noteEditor();

        applied(invoice, new Change(SET, "total", "-12.340000"), new Change(SET, "dueDate", "2028-02-29"),
                new Change(SET, "currency", "USD"), new Change(SET, "recipient.taxId", "B12345674"));
        applied(note, new Change(SET, "packageCount", "999999999"),
                new Change(SET, "receiptSignaturePresent", "true"));

        assertThat(invoice(invoice).total().value()).isEqualTo(new BigDecimal("-12.340000"));
        assertThat(invoice(invoice).dueDate().value()).isEqualTo(LocalDate.of(2028, 2, 29));
        assertThat(invoice(invoice).currency().value()).isEqualTo("USD");
        assertThat(invoice(invoice).recipient().taxId().value()).isEqualTo("B12345674");
        DeliveryNoteExtraction deliveryNote = (DeliveryNoteExtraction) note.extraction();
        assertThat(deliveryNote.packageCount().value()).isEqualTo(999_999_999);
        assertThat(deliveryNote.receiptSignaturePresent().value()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.5", "999999999999999", "999999999999999.999999", " 10.00\u00A0", "\t5\u202F"})
    void decimalesValidos(String value) {
        applied(invoiceEditor(), new Change(SET, "total", value));
    }

    @ParameterizedTest
    @CsvSource({"total,1.", "total,.5", "total,1.1234567", "total,--1", "total,1 000", "total,١",
            "issueDate,2026-2-3", "issueDate,2026-13-01", "issueDate,+2026-01-01", "currency,EURO", "currency,ZZZ",
            "issuer.taxId,b12345674", "issuer.taxId,AAAAAAAAAAAAAAAAAAAAA", "taxBreakdown[0].rate,21%"})
    void formatosNoValidosDeLaFactura(String path, String value) {
        assertError(invoiceEditor(), new Change(SET, path, value), "changes[0].value",
                ReviewErrorCode.INVALID_FORMAT);
    }

    @ParameterizedTest
    @CsvSource({"packageCount,1234567890", "packageCount,03", "receiptSignaturePresent,TRUE",
            "receiptSignaturePresent,1"})
    void formatosNoValidosDelAlbaran(String path, String value) {
        assertError(noteEditor(), new Change(SET, path, value), "changes[0].value", ReviewErrorCode.INVALID_FORMAT);
    }

    @Test
    void elOrdenDeLasComprobacionesDeUnTexto() {
        Map<String, ReviewErrorCode> cases = new HashMap<>();
        cases.put("", ReviewErrorCode.REQUIRED);
        cases.put("\n\t\u00A0\u202F", ReviewErrorCode.REQUIRED);
        cases.put("a\u200Bb", ReviewErrorCode.INVALID_CHARACTERS);
        cases.put("a\u2028b", ReviewErrorCode.INVALID_CHARACTERS);
        cases.put("a\u2029b", ReviewErrorCode.INVALID_CHARACTERS);
        cases.put("a\uD800b", ReviewErrorCode.INVALID_CHARACTERS);
        cases.put("\u0000" + "A".repeat(600), ReviewErrorCode.INVALID_CHARACTERS);
        cases.put("A".repeat(501), ReviewErrorCode.TOO_LONG);

        for (String path : List.of("total", "number")) {
            cases.forEach((value, code) ->
                    assertError(invoiceEditor(), new Change(SET, path, value), "changes[0].value", code));
        }
    }

    @Test
    void laLongitudSeCuentaEnPuntosDeCodigo() {
        String emoji = "😀";

        applied(invoiceEditor(), new Change(SET, "number", emoji.repeat(500)));

        assertError(invoiceEditor(), new Change(SET, "number", emoji.repeat(501)), "changes[0].value",
                ReviewErrorCode.TOO_LONG);
    }

    @ParameterizedTest
    @ValueSource(strings = {"total.value", "total[0]", "issuer[0].name", "lines.amount", "lines[00].amount",
            "lines[0]amount", "lines[0].amount.", ".total", "Total", " total", "lines[0][0].amount",
            "metadata", "formatIssues[0]", "withholding"})
    void rutasQueNoExisten(String path) {
        assertError(invoiceEditor(), new Change(SET, path, null), "changes[0].path", ReviewErrorCode.UNKNOWN_PATH);
    }

    @Test
    void addNoAdmiteLasIncidenciasDeFormato() {
        assertError(invoiceEditor(), new Change(ADD, "formatIssues", null), "changes[0].path",
                ReviewErrorCode.UNKNOWN_PATH);
    }

    @Test
    void setQuitaLaIncidenciaDeSuRutaYLasQueLaContienen() {
        ObjectNode raw = rawInvoice();
        RawFixtures.array(raw, "lines").set(1, "x");
        raw.put("issuer", "y");
        RawFixtures.setValue(raw, "lines[0].amount", "1,2,3");
        ExtractionEditor editor = new ExtractionEditor(normalize(DocumentType.INVOICE, raw));
        assertThat(editor.extraction().formatIssues()).extracting(FormatIssue::path)
                .containsExactlyInAnyOrder("issuer", "lines[1]", "lines[0].amount");

        applied(editor, new Change(SET, "lines[1].amount", "50.00"));
        assertThat(editor.extraction().formatIssues()).extracting(FormatIssue::path)
                .containsExactlyInAnyOrder("issuer", "lines[0].amount");

        applied(editor, new Change(SET, "issuer.name", null), new Change(SET, "lines[0].amount", null));
        assertThat(editor.extraction().formatIssues()).isEmpty();
    }

    @Test
    void addYRemoveEnLasDosListas() {
        ExtractionEditor editor = invoiceEditor();

        List<AppliedChange> applied = applied(editor, new Change(ADD, "taxBreakdown", null),
                new Change(SET, "taxBreakdown[1].rate", "10"), new Change(REMOVE, "taxBreakdown[0]", null));

        assertThat(invoice(editor).taxBreakdown()).containsExactly(new InvoiceExtraction.TaxEntry(
                ExtractedField.absent(), new ExtractedField<>(new BigDecimal("10"), null, null),
                ExtractedField.absent()));
        assertThat(editor.correctedPaths()).containsExactly("taxBreakdown[0].rate");
        assertThat(applied.get(2).removedEntry())
                .isEqualTo(Map.of("base", "150.00", "rate", "21", "amount", "31.50"));
    }

    @Test
    void removeNoTocaLasOtrasListas() {
        ExtractionEditor editor = invoiceEditor();

        applied(editor, new Change(SET, "taxBreakdown[0].rate", "21"), new Change(SET, "total", "1"),
                new Change(REMOVE, "lines[0]", null));

        assertThat(editor.correctedPaths()).containsExactly("total", "taxBreakdown[0].rate");
    }

    @Test
    void unCambioNoValidoNoSeAplicaAlComprobarLosSiguientes() {
        ExtractionEditor editor = invoiceEditor();
        ExtractionResult before = editor.extraction();

        ExtractionEditor.Outcome outcome = editor.apply(List.of(new Change(ADD, "lineas", null),
                new Change(SET, "lines[2].amount", "1.00"), new Change(SET, "total", "x"),
                new Change(SET, "number", "1")));

        assertThat(outcome.errors()).containsExactly(
                new ReviewError("changes[0].path", ReviewErrorCode.UNKNOWN_PATH),
                new ReviewError("changes[1].path", ReviewErrorCode.UNKNOWN_PATH),
                new ReviewError("changes[2].value", ReviewErrorCode.INVALID_FORMAT));
        assertThat(outcome.applied()).isEmpty();
        assertThat(editor.extraction()).isEqualTo(before);
        assertThat(editor.correctedPaths()).isEmpty();
    }

    @Test
    void laEntradaBorradaAdmiteNulosYEsInmutable() {
        Map<String, String> entry = new HashMap<>();
        entry.put("description", "Portes");
        entry.put("amount", null);

        AppliedChange change = new AppliedChange(REMOVE, "lines[0]", null, null, entry);
        entry.put("description", "otra");

        assertThat(change.removedEntry()).containsEntry("description", "Portes").containsEntry("amount", null);
        assertThatThrownBy(() -> change.removedEntry().put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void lasRutasSeEscribenComoSeLeen() {
        for (String path : Arrays.asList("total", "issuer.taxId", "lines", "lines[10]", "lines[10].amount")) {
            assertThat(FieldPath.parse(path).orElseThrow()).hasToString(path);
        }
        assertThat(FieldPath.parse("lines[1]").orElseThrow().contains(FieldPath.parse("lines[10].amount")
                .orElseThrow())).isFalse();
    }
}
