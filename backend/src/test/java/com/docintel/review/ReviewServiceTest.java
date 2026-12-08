package com.docintel.review;

import static com.docintel.review.ChangeOperation.ADD;
import static com.docintel.review.ChangeOperation.REMOVE;
import static com.docintel.review.ChangeOperation.SET;
import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DeliveryNoteExtraction;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractedField;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.FormatIssue;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import com.docintel.validation.DeliveryNoteValidator;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import com.docintel.validation.InvoiceValidator;
import com.docintel.validation.ValidationDecision;
import com.docintel.validation.ValidationReport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * «El servicio de revisión»: {@link ReviewService} sin Spring, con un repositorio en memoria y un reloj fijo. Los
 * documentos salen de las fixtures brutas, normalizadas y validadas con su texto de página. Ningún test llama a un LLM.
 */
class ReviewServiceTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-09T09:30:00.123456789Z"), ZoneOffset.UTC);
    private static final String ANA = "Ana López";

    private final InMemoryReviewRepository repository = new InMemoryReviewRepository();
    private final ReviewService service = new ReviewService(repository, CLOCK);

    // --- Documentos ---

    private static ObjectNode rawInvoice() {
        return RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
    }

    private static ObjectNode rawDoubtfulInvoice() {
        return RawFixtures.set(rawInvoice(), "total", "180,00", 1, "TOTAL 181,50");
    }

    private static ObjectNode rawDeliveryNote() {
        return RawFixtures.load(RawFixtures.DELIVERY_NOTE_ALB_0457);
    }

    private void save(UUID id, ExtractionResult extraction, ValidationReport validation, Map<Integer, String> pages) {
        repository.add(new ReviewRecord(id, Optional.of(extraction), Optional.of(validation), pages,
                ReviewStatus.initial(validation.decision() == ValidationDecision.NEEDS_REVIEW), 0, List.of()));
    }

    private void saveInvoice(UUID id, ObjectNode raw) {
        Map<Integer, String> pages = RawFixtures.pages(RawFixtures.INVOICE_F_2026_001);
        var invoice = (InvoiceExtraction) new FakeDocumentExtractor(raw).extract(DocumentType.INVOICE, pages);
        save(id, invoice, new InvoiceValidator().validate(invoice, pages), pages);
    }

    private void saveInvoice(ObjectNode raw) {
        saveInvoice(ID, raw);
    }

    private void saveDeliveryNote(UUID id, ObjectNode raw) {
        Map<Integer, String> pages = RawFixtures.pages(RawFixtures.DELIVERY_NOTE_ALB_0457);
        var note = (DeliveryNoteExtraction) new FakeDocumentExtractor(raw).extract(DocumentType.DELIVERY_NOTE, pages);
        save(id, note, new DeliveryNoteValidator().validate(note, pages), pages);
    }

    private void saveWithoutExtraction(UUID id, ReviewStatus status) {
        repository.add(new ReviewRecord(id, Optional.empty(), Optional.empty(), Map.of(1, ""), status, 0, List.of()));
    }

    // --- Acciones ---

    private static Change set(String path, String value) {
        return new Change(SET, path, value);
    }

    private static Change add(String path) {
        return new Change(ADD, path, null);
    }

    private static Change remove(String path) {
        return new Change(REMOVE, path, null);
    }

    private Review current(UUID id) {
        return service.find(id).orElseThrow();
    }

    private Review current() {
        return current(ID);
    }

    /** Corrección de «Ana López» con la versión actual. */
    private ReviewResult correct(UUID id, Change... changes) {
        return service.correct(id, current(id).version(), ANA, List.of(changes));
    }

    /** Corrección que se tiene que aplicar; comprueba que el resultado es el mismo que se lee después. */
    private Review corrected(Change... changes) {
        return applied(ID, correct(ID, changes));
    }

    private Review applied(UUID id, ReviewResult result) {
        assertThat(result).isInstanceOf(ReviewResult.Applied.class);
        Review review = ((ReviewResult.Applied) result).review();
        assertThat(current(id)).isEqualTo(review);
        return review;
    }

    private static void assertInvalid(ReviewResult result, String field, ReviewErrorCode code) {
        assertThat(result).isEqualTo(new ReviewResult.Invalid(List.of(new ReviewError(field, code))));
    }

    private static InvoiceExtraction invoice(Review review) {
        return (InvoiceExtraction) review.extraction().orElseThrow();
    }

    private static DeliveryNoteExtraction note(Review review) {
        return (DeliveryNoteExtraction) review.extraction().orElseThrow();
    }

    private static List<Finding> findings(Review review) {
        return review.validation().orElseThrow().findings();
    }

    private static <T> ExtractedField<T> written(T value) {
        return new ExtractedField<>(value, null, null);
    }

    private static Finding incoherentTotal(String total) {
        return Finding.of(FindingCode.TOTAL_INCOHERENTE, "total", total, "181.50");
    }

    private InvoiceExtraction original() {
        return (InvoiceExtraction) repository.find(ID).orElseThrow().extraction().orElseThrow();
    }

    // --- Estado tras una corrección ---

    // Spec: document-review / Requirement: Estado tras una corrección / Scenario: La corrección elimina todos los errores
    @Test
    void laCorreccionEliminaTodosLosErrores() {
        saveInvoice(rawDoubtfulInvoice());
        assertThat(findings(current())).containsExactly(incoherentTotal("180.00"));
        assertThat(current().status()).isEqualTo(ReviewStatus.PENDING);

        Review review = corrected(set("total", "181.50"));

        assertThat(review.validation()).contains(new ValidationReport(ValidationDecision.VALID, List.of()));
        assertThat(review.status()).isEqualTo(ReviewStatus.PENDING);
        assertThat(review.version()).isEqualTo(1);
    }

    // Spec: document-review / Requirement: Estado tras una corrección / Scenario: La corrección introduce un error en una factura válida
    @Test
    void laCorreccionIntroduceUnErrorEnUnaFacturaValida() {
        saveInvoice(rawInvoice());
        assertThat(current().status()).isEqualTo(ReviewStatus.NOT_REQUIRED);

        Review first = corrected(set("total", "180.00"));
        Review second = corrected(set("total", "181.50"));

        assertThat(findings(first)).containsExactly(incoherentTotal("180.00"));
        assertThat(first.status()).isEqualTo(ReviewStatus.PENDING);
        assertThat(findings(second)).isEmpty();
        assertThat(second.status()).isEqualTo(ReviewStatus.PENDING);
    }

    // Spec: document-review / Requirement: Estado tras una corrección / Scenario: Corrección sin errores en una factura válida
    @Test
    void correccionSinErroresEnUnaFacturaValida() {
        saveInvoice(rawInvoice());

        Review review = corrected(set("currency", "EUR"));

        assertThat(review.status()).isEqualTo(ReviewStatus.NOT_REQUIRED);
        assertThat(review.version()).isEqualTo(1);
    }

    // --- Acciones permitidas ---

    // Spec: document-review / Requirement: Acciones permitidas / Scenario: Documento cerrado
    @Test
    void documentoCerrado() {
        saveInvoice(ID, rawInvoice());
        saveInvoice(OTHER_ID, rawInvoice());
        applied(ID, service.approve(ID, 0, ANA, null));
        applied(OTHER_ID, service.reject(OTHER_ID, 0, ANA, "Duplicada"));

        for (UUID id : List.of(ID, OTHER_ID)) {
            Review before = current(id);

            assertThat(service.correct(id, 1, ANA, List.of(set("currency", "EUR"))))
                    .isEqualTo(new ReviewResult.Closed());
            assertThat(service.approve(id, 1, ANA, "Motivo")).isEqualTo(new ReviewResult.Closed());
            assertThat(service.reject(id, 1, ANA, "Motivo")).isEqualTo(new ReviewResult.Closed());

            assertThat(current(id)).isEqualTo(before);
            assertThat(before.version()).isEqualTo(1);
            assertThat(before.history()).hasSize(1);
        }
        assertThat(current(ID).status()).isEqualTo(ReviewStatus.APPROVED);
        assertThat(current(OTHER_ID).status()).isEqualTo(ReviewStatus.REJECTED);
    }

    // Spec: document-review / Requirement: Acciones permitidas / Scenario: Documento sin extracción
    @Test
    void documentoSinExtraccion() {
        saveWithoutExtraction(ID, ReviewStatus.PENDING);
        saveWithoutExtraction(OTHER_ID, ReviewStatus.NOT_REQUIRED);

        for (UUID id : List.of(ID, OTHER_ID)) {
            assertThat(correct(id, set("total", "1.00"))).isEqualTo(new ReviewResult.WithoutExtraction());
            assertThat(service.approve(id, 0, ANA, "Motivo")).isEqualTo(new ReviewResult.WithoutExtraction());
            assertThat(current(id).version()).isZero();

            Review review = applied(id, service.reject(id, 0, ANA, "No es una factura"));

            assertThat(review.status()).isEqualTo(ReviewStatus.REJECTED);
            assertThat(review.version()).isEqualTo(1);
            assertThat(review.extraction()).isEmpty();
            assertThat(review.validation()).isEmpty();
        }
    }

    // Spec: document-review / Requirement: Acciones permitidas / Scenario: Documento inexistente
    @Test
    void documentoInexistente() {
        UUID unknown = UUID.fromString("3f2b8c1e-0000-4000-8000-000000000000");

        assertThat(service.approve(unknown, 0, ANA, null)).isEqualTo(new ReviewResult.NotFound());
        assertThat(service.find(unknown)).isEmpty();
    }

    // --- Datos originales y datos actuales ---

    // Spec: document-review / Requirement: Datos originales y datos actuales / Scenario: Original intacto tras dos correcciones
    @Test
    void originalIntactoTrasDosCorrecciones() {
        saveInvoice(rawDoubtfulInvoice());
        InvoiceExtraction before = original();

        corrected(set("total", "190.00"));
        Review review = corrected(set("total", "181.50"));

        assertThat(original()).isEqualTo(before);
        assertThat(original().total())
                .isEqualTo(new ExtractedField<>(new BigDecimal("180.00"), 1, "TOTAL 181,50"));
        assertThat(repository.find(ID).orElseThrow().validation().orElseThrow().findings())
                .containsExactly(incoherentTotal("180.00"));
        InvoiceExtraction expected = new InvoiceExtraction(before.number(), before.series(), before.issueDate(),
                before.dueDate(), before.taxableBase(), written(new BigDecimal("181.50")), before.currency(),
                before.paymentMethod(), before.issuer(), before.recipient(), before.lines(), before.taxBreakdown(),
                before.withholding(), before.formatIssues(), before.metadata());
        assertThat(invoice(review)).isEqualTo(expected);
    }

    // --- Corrección de un campo ---

    // Spec: document-review / Requirement: Corrección de un campo / Scenario: Fecha, moneda y texto
    @Test
    void fechaMonedaYTexto() {
        saveInvoice(rawInvoice());

        Review review = corrected(set("paymentMethod", "  Transferencia  "), set("currency", "EUR"),
                set("dueDate", "2026-12-27"));

        assertThat(invoice(review).paymentMethod()).isEqualTo(written("Transferencia"));
        assertThat(invoice(review).currency()).isEqualTo(written("EUR"));
        assertThat(invoice(review).dueDate()).isEqualTo(written(LocalDate.of(2026, 12, 27)));
        assertThat(review.correctedPaths()).containsExactly("dueDate", "currency", "paymentMethod");
        assertThat(findings(review)).isEmpty();
    }

    // Spec: document-review / Requirement: Corrección de un campo / Scenario: Campos del albarán
    @Test
    void camposDelAlbaran() {
        saveDeliveryNote(ID, rawDeliveryNote());

        Review review = corrected(set("packageCount", "4"), set("totalWeight", "13.250"),
                set("receiptSignaturePresent", null));

        assertThat(note(review).packageCount()).isEqualTo(written(4));
        assertThat(note(review).totalWeight().value()).isEqualTo(new BigDecimal("13.250"));
        assertThat(note(review).totalWeight().value().scale()).isEqualTo(3);
        assertThat(note(review).receiptSignaturePresent()).isEqualTo(ExtractedField.absent());
    }

    // Spec: document-review / Requirement: Corrección de un campo / Scenario: Todas las hojas se pueden corregir
    @Test
    void todasLasHojasSePuedenCorregir() {
        saveInvoice(ID, rawInvoice());
        saveDeliveryNote(OTHER_ID, rawDeliveryNote());
        // Las hojas salen de la salida bruta, que sigue el esquema, y no del propio editor.
        List<String> invoiceLeaves = leaves(rawInvoice());
        List<String> noteLeaves = leaves(rawDeliveryNote());
        assertThat(invoiceLeaves).hasSize(28).contains("number", "recipient.address", "lines[1].unitPrice",
                "taxBreakdown[0].rate", "withholding.amount");
        assertThat(noteLeaves).hasSize(22).contains("receiptSignaturePresent", "customer.taxId", "lines[0].unit");

        for (String path : invoiceLeaves) {
            Review review = applied(ID, correct(ID, set(path, null)));
            assertThat(review.history().getLast().changes()).singleElement()
                    .satisfies(change -> assertThat(change.newValue()).isNull());
        }
        for (String path : noteLeaves) {
            applied(OTHER_ID, correct(OTHER_ID, set(path, null)));
        }

        assertThat(current(ID).correctedPaths()).containsExactlyInAnyOrderElementsOf(invoiceLeaves);
        assertThat(current(OTHER_ID).correctedPaths()).containsExactlyInAnyOrderElementsOf(noteLeaves);
        InvoiceExtraction.Party noParty = new InvoiceExtraction.Party(absent(), absent(), absent());
        InvoiceExtraction.Line noLine = new InvoiceExtraction.Line(absent(), absent(), absent(), absent());
        assertThat(invoice(current(ID))).isEqualTo(new InvoiceExtraction(absent(), absent(), absent(), absent(),
                absent(), absent(), absent(), absent(), noParty, noParty, List.of(noLine, noLine),
                List.of(new InvoiceExtraction.TaxEntry(absent(), absent(), absent())),
                new InvoiceExtraction.Withholding(absent(), absent(), absent()), List.of(), Optional.empty()));
        DeliveryNoteExtraction.Party noNoteParty = new DeliveryNoteExtraction.Party(absent(), absent());
        assertThat(note(current(OTHER_ID))).isEqualTo(new DeliveryNoteExtraction(absent(), absent(), absent(),
                absent(), absent(), absent(), absent(), absent(), absent(), absent(), absent(), absent(),
                noNoteParty, noNoteParty, List.of(new DeliveryNoteExtraction.Line(absent(), absent(), absent(),
                        absent(), absent(), absent())), List.of(), Optional.empty()));
    }

    private static <T> ExtractedField<T> absent() {
        return ExtractedField.absent();
    }

    private static List<String> leaves(ObjectNode raw) {
        List<String> paths = new ArrayList<>();
        collectLeaves(raw, "", paths);
        return paths;
    }

    private static void collectLeaves(tools.jackson.databind.JsonNode node, String path, List<String> out) {
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collectLeaves(node.get(i), path + "[" + i + "]", out);
            }
        } else if (node.has("quote")) {
            out.add(path);
        } else {
            node.propertyNames().forEach(name ->
                    collectLeaves(node.get(name), path.isEmpty() ? name : path + "." + name, out));
        }
    }

    // --- Cambios no válidos ---

    // Spec: document-review / Requirement: Cambios no válidos / Scenario: Un cambio válido y otro no
    @Test
    void unCambioValidoYOtroNo() {
        saveInvoice(rawDoubtfulInvoice());

        ReviewResult result = correct(ID, set("total", "181.50"), set("issueDate", "27/11/2026"));

        assertInvalid(result, "changes[1].value", ReviewErrorCode.INVALID_FORMAT);
        assertThat(invoice(current()).total().value()).isEqualTo(new BigDecimal("180.00"));
        assertThat(current().version()).isZero();
        assertThat(current().history()).isEmpty();
    }

    // Spec: document-review / Requirement: Cambios no válidos / Scenario: Rutas que no existen
    @Test
    void rutasQueNoExisten() {
        saveInvoice(rawInvoice());
        List<Change> changes = new ArrayList<>();
        for (String path : List.of("", "totals", "issuer", "lines[0]", "lines[2].amount", "lines[-1].amount",
                "lines[99999999999].amount", "metadata", "formatIssues")) {
            changes.add(set(path, "1"));
        }
        changes.addAll(List.of(add("issuer"), add("lines[0]"), remove("lines"), remove("lines[2]"),
                remove("total")));

        for (Change change : changes) {
            assertInvalid(correct(ID, change), "changes[0].path", ReviewErrorCode.UNKNOWN_PATH);
        }
        assertThat(current().version()).isZero();
    }

    // Spec: document-review / Requirement: Cambios no válidos / Scenario: Número de cambios
    @Test
    void numeroDeCambios() {
        saveInvoice(rawInvoice());

        assertInvalid(service.correct(ID, 0, ANA, List.of()), "changes", ReviewErrorCode.REQUIRED);
        assertInvalid(service.correct(ID, 0, ANA, Collections.nCopies(101, set("currency", "EUR"))), "changes",
                ReviewErrorCode.TOO_MANY);
        applied(ID, service.correct(ID, 0, ANA, Collections.nCopies(100, set("currency", "EUR"))));
    }

    // --- Formato de los valores corregidos ---

    // Spec: document-review / Requirement: Formato de los valores corregidos / Scenario: Valores con formato no válido
    @Test
    void valoresConFormatoNoValido() {
        saveInvoice(ID, rawInvoice());
        saveDeliveryNote(OTHER_ID, rawDeliveryNote());

        for (Change change : List.of(set("total", "180,00"), set("total", "1.250.000"), set("total", "1e3"),
                set("total", "+5"), set("total", "0150.00"), set("total", "1234567890123456"),
                set("issueDate", "27/11/2026"), set("issueDate", "2026-02-31"), set("currency", "eur"),
                set("currency", "EUX"), set("issuer.taxId", "B-12345674"))) {
            assertInvalid(correct(ID, change), "changes[0].value", ReviewErrorCode.INVALID_FORMAT);
        }
        for (Change change : List.of(set("packageCount", "2.5"), set("packageCount", "-1"),
                set("receiptSignaturePresent", "false"))) {
            assertInvalid(correct(OTHER_ID, change), "changes[0].value", ReviewErrorCode.INVALID_FORMAT);
        }
    }

    // Spec: document-review / Requirement: Formato de los valores corregidos / Scenario: Textos no válidos
    @Test
    void textosNoValidos() {
        saveInvoice(rawInvoice());

        assertInvalid(correct(ID, set("issuer.name", "   ")), "changes[0].value", ReviewErrorCode.REQUIRED);
        assertInvalid(correct(ID, set("issuer.name", "Talleres\nNorte")), "changes[0].value",
                ReviewErrorCode.INVALID_CHARACTERS);
        assertInvalid(correct(ID, set("issuer.name", "Talleres\u0000")), "changes[0].value",
                ReviewErrorCode.INVALID_CHARACTERS);
        assertInvalid(correct(ID, set("issuer.name", "A".repeat(501))), "changes[0].value",
                ReviewErrorCode.TOO_LONG);

        assertThat(invoice(corrected(set("issuer.name", "A".repeat(500)))).issuer().name().value()).hasSize(500);
        assertThat(invoice(corrected(set("issuer.name", "Talleres Norte\n"))).issuer().name())
                .isEqualTo(written("Talleres Norte"));
    }

    // --- Validación de los campos corregidos ---

    // Spec: document-review / Requirement: Validación de los campos corregidos / Scenario: Confirmar un valor sin respaldo
    @Test
    void confirmarUnValorSinRespaldo() {
        ObjectNode raw = rawInvoice();
        RawFixtures.set(raw, "total", "181,50", 1, "NO ESTÁ EN LA PÁGINA");
        RawFixtures.set(raw, "number", "F-2026/001", 1, "NO ESTÁ EN LA PÁGINA");
        saveInvoice(raw);

        Review review = corrected(set("total", "181.50"));

        assertThat(findings(review)).containsExactly(Finding.of(FindingCode.SIN_RESPALDO, "number"));
        assertThat(invoice(review).total()).isEqualTo(written(new BigDecimal("181.50")));
    }

    private static ObjectNode rawInvoiceWithInvalidDate() {
        return RawFixtures.set(rawInvoice(), "issueDate", "31/02/2026", 1, "Fecha: 27/11/2026");
    }

    // Spec: document-review / Requirement: Validación de los campos corregidos / Scenario: Corregir una fecha con formato no válido
    @Test
    void corregirUnaFechaConFormatoNoValido() {
        saveInvoice(rawInvoiceWithInvalidDate());

        Review review = corrected(set("issueDate", "2026-11-27"));

        assertThat(findings(review)).isEmpty();
        assertThat(invoice(review).formatIssues()).isEmpty();
        assertThat(original().formatIssues())
                .containsExactly(new FormatIssue("issueDate", "31/02/2026", 1, "Fecha: 27/11/2026"));
    }

    // Spec: document-review / Requirement: Validación de los campos corregidos / Scenario: Vaciar un campo obligatorio con formato no válido
    @Test
    void vaciarUnCampoObligatorioConFormatoNoValido() {
        saveInvoice(rawInvoiceWithInvalidDate());

        Review review = corrected(set("issueDate", null));

        assertThat(findings(review))
                .containsExactly(Finding.of(FindingCode.CAMPO_OBLIGATORIO_AUSENTE, "issueDate"));
    }

    // Spec: document-review / Requirement: Validación de los campos corregidos / Scenario: Vaciar un importe de línea
    @Test
    void vaciarUnImporteDeLinea() {
        saveInvoice(RawFixtures.set(rawInvoice(), "lines[0].amount", "110,00", 1, "Tornillos M6"));
        assertThat(findings(current())).extracting(Finding::code)
                .containsExactly(FindingCode.SUMA_LINEAS_INCOHERENTE);

        Review corrected = corrected(set("lines[0].amount", null));

        assertThat(findings(corrected))
                .containsExactly(Finding.of(FindingCode.REGLA_NO_EVALUABLE, "lines[0].amount"));
        assertThat(corrected.validation().orElseThrow().decision()).isEqualTo(ValidationDecision.VALID);
        Review approved = applied(ID, service.approve(ID, 1, ANA, null));
        assertThat(approved.status()).isEqualTo(ReviewStatus.APPROVED);
        assertThat(approved.history().getFirst().changes())
                .containsExactly(new AppliedChange(SET, "lines[0].amount", "110.00", null, null));
    }

    // Spec: document-review / Requirement: Validación de los campos corregidos / Scenario: NIF corregido con control incorrecto
    @Test
    void nifCorregidoConControlIncorrecto() {
        saveInvoice(rawInvoice());

        Review review = corrected(set("issuer.taxId", "B12345678"));

        assertThat(findings(review))
                .containsExactly(Finding.of(FindingCode.NIF_INVALIDO, "issuer.taxId", "B12345678"));
    }

    // --- Añadir y borrar entradas ---

    private static Change[] missingNoteLine() {
        return new Change[] {add("lines"), set("lines[0].description", "Tornillos M6"),
                set("lines[0].quantity", "100")};
    }

    // Spec: document-review / Requirement: Añadir y borrar entradas / Scenario: Albarán sin líneas
    @Test
    void albaranSinLineas() {
        ObjectNode raw = rawDeliveryNote();
        raw.putArray("lines");
        saveDeliveryNote(ID, raw);
        assertThat(findings(current())).containsExactly(Finding.of(FindingCode.SIN_LINEAS, "lines"));

        Review review = corrected(missingNoteLine());

        assertThat(note(review).lines()).containsExactly(new DeliveryNoteExtraction.Line(absent(),
                written("Tornillos M6"), written(new BigDecimal("100")), absent(), absent(), absent()));
        assertThat(findings(review)).isEmpty();
        assertThat(((DeliveryNoteExtraction) repository.find(ID).orElseThrow().extraction().orElseThrow()).lines())
                .isEmpty();
    }

    // Spec: document-review / Requirement: Añadir y borrar entradas / Scenario: Lista con formato no válido
    @Test
    void listaConFormatoNoValido() {
        ObjectNode raw = rawDeliveryNote();
        raw.put("lines", "x");
        saveDeliveryNote(ID, raw);
        assertThat(findings(current())).extracting(Finding::code, Finding::path).containsExactly(
                org.assertj.core.groups.Tuple.tuple(FindingCode.FORMATO_INVALIDO, "lines"),
                org.assertj.core.groups.Tuple.tuple(FindingCode.SIN_LINEAS, "lines"));

        Review review = corrected(missingNoteLine());

        assertThat(findings(review)).isEmpty();
    }

    /** Línea inventada por el modelo: su cita no está en la página. */
    private static ObjectNode inventedLine() {
        ObjectNode line = RawFixtures.object("description", null, "quantity", null, "unitPrice", null, "amount", null);
        line.set("description", RawFixtures.field("Arandelas", 1, "Arandelas 10,00"));
        line.set("amount", RawFixtures.field("10,00", 1, "Arandelas 10,00"));
        return line;
    }

    // Spec: document-review / Requirement: Añadir y borrar entradas / Scenario: Borrar una línea inventada
    @Test
    void borrarUnaLineaInventada() {
        ObjectNode raw = rawInvoice();
        RawFixtures.array(raw, "lines").insert(1, inventedLine());
        RawFixtures.set(raw, "lines[2].amount", "12,5,0", 1, "Tuercas M6");
        saveInvoice(raw);

        Review review = corrected(set("lines[2].description", "Tuercas M6 zincadas"), remove("lines[1]"));

        assertThat(invoice(review).lines()).hasSize(2);
        assertThat(invoice(review).lines().get(1).description()).isEqualTo(written("Tuercas M6 zincadas"));
        assertThat(review.correctedPaths()).containsExactly("lines[1].description");
        assertThat(findings(review))
                .containsExactly(Finding.of(FindingCode.FORMATO_INVALIDO, "lines[1].amount", "12,5,0"));
    }

    // Spec: document-review / Requirement: Añadir y borrar entradas / Scenario: La línea siguiente no hereda la corrección
    @Test
    void laLineaSiguienteNoHeredaLaCorreccion() {
        ObjectNode raw = rawInvoice();
        RawFixtures.array(raw, "lines").insert(1, inventedLine());
        RawFixtures.set(raw, "lines[2].amount", "50,00", 1, "NO ESTÁ EN LA PÁGINA");
        saveInvoice(raw);

        Review review = corrected(set("lines[1].amount", "10.00"), remove("lines[1]"));

        assertThat(review.correctedPaths()).isEmpty();
        assertThat(findings(review)).containsExactly(Finding.of(FindingCode.SIN_RESPALDO, "lines[1].amount"));
    }

    // Spec: document-review / Requirement: Añadir y borrar entradas / Scenario: Borrar la última línea y añadir otra
    @Test
    void borrarLaUltimaLineaYAnadirOtra() {
        saveInvoice(rawInvoice());

        Review review = corrected(set("lines[1].amount", "50.00"), remove("lines[1]"), add("lines"));

        assertThat(invoice(review).lines()).hasSize(2);
        assertThat(invoice(review).lines().get(1))
                .isEqualTo(new InvoiceExtraction.Line(absent(), absent(), absent(), absent()));
        assertThat(review.correctedPaths()).isEmpty();
        assertThat(findings(review))
                .containsExactly(Finding.of(FindingCode.REGLA_NO_EVALUABLE, "lines[1].amount"));
    }

    // Spec: document-review / Requirement: Añadir y borrar entradas / Scenario: Índices de dos cifras
    @Test
    void indicesDeDosCifras() {
        ObjectNode raw = rawInvoice();
        ArrayNode lines = RawFixtures.array(raw, "lines");
        lines.remove(1);
        for (int i = 1; i < 12; i++) {
            lines.add(lines.get(0).deepCopy());
        }
        RawFixtures.set(raw, "lines[10].amount", "12,5,0", 1, "Tornillos M6");
        saveInvoice(raw);

        Review review = corrected(set("lines[11].description", "C"), set("lines[10].description", "B"),
                set("lines[1].description", "A"), set("lines[1].amount", "1.00"), remove("lines[1]"));

        assertThat(review.correctedPaths()).containsExactly("lines[9].description", "lines[10].description");
        assertThat(invoice(review).lines()).hasSize(11);
        assertThat(invoice(review).lines().get(9).description()).isEqualTo(written("B"));
        assertThat(invoice(review).lines().get(10).description()).isEqualTo(written("C"));
        assertThat(invoice(review).formatIssues()).extracting(FormatIssue::path, FormatIssue::rawValue)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("lines[9].amount", "12,5,0"));
    }

    // Spec: document-review / Requirement: Añadir y borrar entradas / Scenario: Entrada de IVA que faltaba
    @Test
    void entradaDeIvaQueFaltaba() {
        ObjectNode raw = rawInvoice();
        raw.putArray("taxBreakdown");
        saveInvoice(raw);
        assertThat(findings(current())).extracting(Finding::code).containsExactly(FindingCode.TOTAL_INCOHERENTE);

        Review review = corrected(add("taxBreakdown"), set("taxBreakdown[0].base", "150.00"),
                set("taxBreakdown[0].rate", "21"), set("taxBreakdown[0].amount", "31.50"));

        assertThat(findings(review)).isEmpty();
    }

    // --- Aprobación y rechazo ---

    // Spec: document-review / Requirement: Aprobación / Scenario: Aprobar con errores
    @Test
    void aprobarConErrores() {
        saveInvoice(rawDoubtfulInvoice());

        for (String reason : new String[] {null, "   "}) {
            assertInvalid(service.approve(ID, 0, ANA, reason), "reason", ReviewErrorCode.REQUIRED);
            assertThat(current().status()).isEqualTo(ReviewStatus.PENDING);
            assertThat(current().version()).isZero();
        }
        Review review = applied(ID, service.approve(ID, 0, ANA, "El total del papel está mal sumado"));

        assertThat(review.status()).isEqualTo(ReviewStatus.APPROVED);
        assertThat(review.version()).isEqualTo(1);
        assertThat(review.history()).singleElement().satisfies(action ->
                assertThat(action.reason()).isEqualTo("El total del papel está mal sumado"));
        assertThat(findings(review)).containsExactly(incoherentTotal("180.00"));
    }

    // Spec: document-review / Requirement: Aprobación / Scenario: Aprobar sin errores
    @Test
    void aprobarSinErrores() {
        saveInvoice(ID, rawInvoice());
        saveInvoice(OTHER_ID, rawDoubtfulInvoice());
        applied(OTHER_ID, correct(OTHER_ID, set("total", "181.50")));

        for (UUID id : List.of(ID, OTHER_ID)) {
            Review before = current(id);

            Review review = applied(id, service.approve(id, before.version(), ANA, null));

            assertThat(review.status()).isEqualTo(ReviewStatus.APPROVED);
            assertThat(review.history().getLast().reason()).isNull();
            assertThat(review.extraction()).isEqualTo(before.extraction());
        }
    }

    // Spec: document-review / Requirement: Rechazo / Scenario: Rechazar una factura válida
    @Test
    void rechazarUnaFacturaValida() {
        saveInvoice(rawInvoice());

        assertInvalid(service.reject(ID, 0, ANA, null), "reason", ReviewErrorCode.REQUIRED);
        Review review = applied(ID, service.reject(ID, 0, ANA, "Factura de otra empresa"));

        assertThat(review.status()).isEqualTo(ReviewStatus.REJECTED);
        assertThat(review.version()).isEqualTo(1);
        assertThat(review.history()).singleElement().satisfies(action ->
                assertThat(action.reason()).isEqualTo("Factura de otra empresa"));
    }

    // --- Nombre y motivo ---

    // Spec: document-review / Requirement: Nombre y motivo / Scenario: Límites del nombre y del motivo
    @Test
    void limitesDelNombreYDelMotivo() {
        saveInvoice(rawInvoice());

        assertInvalid(service.reject(ID, 0, null, "Duplicada"), "reviewer", ReviewErrorCode.REQUIRED);
        assertInvalid(service.reject(ID, 0, "  ", "Duplicada"), "reviewer", ReviewErrorCode.REQUIRED);
        assertInvalid(service.reject(ID, 0, "A".repeat(81), "Duplicada"), "reviewer", ReviewErrorCode.TOO_LONG);
        assertInvalid(service.reject(ID, 0, "Ana\nLópez", "Duplicada"), "reviewer",
                ReviewErrorCode.INVALID_CHARACTERS);
        assertInvalid(service.reject(ID, 0, "Ana\u202E", "Duplicada"), "reviewer",
                ReviewErrorCode.INVALID_CHARACTERS);

        assertThat(service.reject(ID, 0, "", "A".repeat(501))).isEqualTo(new ReviewResult.Invalid(List.of(
                new ReviewError("reviewer", ReviewErrorCode.REQUIRED),
                new ReviewError("reason", ReviewErrorCode.TOO_LONG))));
        assertThat(current().version()).isZero();
        applied(ID, service.reject(ID, 0, "A".repeat(80), "A".repeat(500)));
    }

    // Spec: document-review / Requirement: Nombre y motivo / Scenario: Nombre libre sin espacios exteriores
    @Test
    void nombreLibreSinEspaciosExteriores() {
        saveInvoice(rawInvoice());

        applied(ID, service.correct(ID, 0, "  Ana López  ", List.of(set("currency", "EUR"))));
        Review review = applied(ID, service.approve(ID, 1, "Cualquiera", null));

        assertThat(review.history()).extracting(ReviewAction::reviewer).containsExactly("Ana López", "Cualquiera");
    }

    // --- Control de versiones ---

    // Spec: document-review / Requirement: Control de versiones / Scenario: Dos personas con la misma versión
    @Test
    void dosPersonasConLaMismaVersion() {
        saveInvoice(rawDoubtfulInvoice());

        applied(ID, service.correct(ID, 0, ANA, List.of(set("total", "181.50"))));
        ReviewResult late = service.correct(ID, 0, "Luis Gil", List.of(set("total", "200.00")));
        ReviewResult future = service.correct(ID, 5, "Luis Gil", List.of(set("total", "200.00")));

        assertThat(late).isEqualTo(new ReviewResult.VersionConflict());
        assertThat(future).isEqualTo(new ReviewResult.VersionConflict());
        assertThat(invoice(current()).total().value()).isEqualTo(new BigDecimal("181.50"));
        assertThat(current().version()).isEqualTo(1);
        assertThat(current().history()).hasSize(1);
    }

    // Spec: document-review / Requirement: Control de versiones / Scenario: Carrera al guardar
    @Test
    void carreraAlGuardar() {
        saveInvoice(rawInvoice());
        ReviewRepository losing = new ReviewRepository() {
            @Override
            public Optional<ReviewRecord> find(UUID id) {
                return repository.find(id);
            }

            @Override
            public void append(UUID id, int expectedVersion, ReviewAction action, ReviewStatus newStatus) {
                throw new ReviewVersionConflictException();
            }
        };

        assertThat(new ReviewService(losing, CLOCK).approve(ID, 0, ANA, null))
                .isEqualTo(new ReviewResult.VersionConflict());
    }

    // --- Historial y log ---

    // Spec: document-review / Requirement: Historial / Scenario: Corrección y aprobación
    @Test
    void correccionYAprobacion() {
        saveInvoice(rawDoubtfulInvoice());

        corrected(set("total", "181.50"), add("lines"), remove("lines[1]"));
        Review review = applied(ID, service.approve(ID, 1, "Luis Gil", "Revisada con el papel"));

        Instant now = Instant.parse("2026-12-09T09:30:00.123456Z");
        Map<String, String> removed = new LinkedHashMap<>();
        removed.put("description", "Tuercas M6");
        removed.put("quantity", "50");
        removed.put("unitPrice", "1.00");
        removed.put("amount", "50.00");
        assertThat(review.history()).containsExactly(
                new ReviewAction(1, ReviewActionType.CORRECTION, ANA, null, now, List.of(
                        new AppliedChange(SET, "total", "180.00", "181.50", null),
                        new AppliedChange(ADD, "lines", null, null, null),
                        new AppliedChange(REMOVE, "lines[1]", null, null, removed))),
                new ReviewAction(2, ReviewActionType.APPROVAL, "Luis Gil", "Revisada con el papel", now, List.of()));
    }

    // Spec: document-review / Requirement: Registro de la revisión sin datos / Scenario: Log de una revisión
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logDeUnaRevision(CapturedOutput output) {
        saveInvoice(rawDoubtfulInvoice());

        applied(ID, service.correct(ID, 0, "Ana Secreta", List.of(set("total", "98765.43"))));
        assertInvalid(service.correct(ID, 1, "Ana Secreta", List.of(set("total", "98765,43"))),
                "changes[0].value", ReviewErrorCode.INVALID_FORMAT);
        applied(ID, service.reject(ID, 1, "Ana Secreta", "Motivo secreto"));

        assertThat(output.getAll())
                .contains("Revisión registrada: id=11111111-1111-1111-1111-111111111111, acción=CORRECTION")
                .contains("Revisión registrada: id=11111111-1111-1111-1111-111111111111, acción=REJECTION")
                .doesNotContain("Ana Secreta", "98765", "Motivo secreto");
    }
}
