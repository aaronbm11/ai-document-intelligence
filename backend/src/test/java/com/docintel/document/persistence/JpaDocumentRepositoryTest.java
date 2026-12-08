package com.docintel.document.persistence;

import static com.docintel.document.PersistenceFixtures.CREATED_AT;
import static com.docintel.document.PersistenceFixtures.ID_1;
import static com.docintel.document.PersistenceFixtures.ID_2;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.PostgresTestcontainer;
import com.docintel.document.DocumentRepository;
import com.docintel.document.DuplicateDocumentException;
import com.docintel.document.NewDocument;
import com.docintel.document.PersistenceFixtures;
import com.docintel.document.PipelineFixtures;
import com.docintel.document.PipelineResult;
import com.docintel.document.StoredDocument;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import com.docintel.processing.TestPdfs;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * «El repositorio de prueba»: el adaptador JPA sobre el PostgreSQL de Testcontainers compartido, con las migraciones
 * aplicadas y las tablas vacías en cada test. Los resultados salen del pipeline de prueba con los fakes; ningún test
 * llama a un LLM real.
 */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = {"docintel.extraction.claude.api-key=",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.docintel.document.persistence.RecordingStatementInspector"})
class JpaDocumentRepositoryTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Autowired
    private DocumentRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTables() {
        jdbc.execute("TRUNCATE document CASCADE");
        RecordingStatementInspector.clear();
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** «Guardar un resultado» con el id indicado. */
    private NewDocument save(UUID id, byte[] pdf, PipelineResult.Completed result) {
        NewDocument document = new NewDocument(id, sha256(pdf), CREATED_AT, pdf, result);
        repository.save(document);
        return document;
    }

    private NewDocument save(byte[] pdf, PipelineResult.Completed result) {
        return save(ID_1, pdf, result);
    }

    private static PipelineResult.Completed invoiceWith(byte[] pdf, ObjectNode raw) {
        return PersistenceFixtures.completed(PipelineFixtures.pipeline(PersistenceFixtures.invoiceClassifier(),
                new FakeDocumentExtractor(raw).withMetadata(PipelineFixtures.EXTRACTION_METADATA)), pdf,
                "factura.pdf");
    }

    private static ObjectNode invoiceRaw(String path, String value, Integer page, String quote) {
        ObjectNode raw = RawFixtures.load(RawFixtures.INVOICE_F_2026_001);
        RawFixtures.set(raw, path, value, page, quote);
        return raw;
    }

    private static byte[] invoiceWithScannedSecondPage() {
        return TestPdfs.builder()
                .nativePage(PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001))
                .scannedPage("TOTAL 181,50")
                .build();
    }

    private static PipelineResult.Completed ambiguous(byte[] pdf) {
        return PersistenceFixtures.completed(PipelineFixtures.pipeline(
                FakeDocumentClassifier.returning(DocumentType.INVOICE, DocumentType.DELIVERY_NOTE),
                PersistenceFixtures.invoiceExtractor()), pdf, null);
    }

    private static PipelineResult.Completed deliveryNote(byte[] pdf) {
        return PersistenceFixtures.completed(PipelineFixtures.pipeline(
                FakeDocumentClassifier.returning(DocumentType.DELIVERY_NOTE),
                FakeDocumentExtractor.fromFixture(RawFixtures.DELIVERY_NOTE_ALB_0457)), pdf, "albaran.pdf");
    }

    private static PipelineResult.Completed unsupported(byte[] pdf) {
        return PersistenceFixtures.completed(PipelineFixtures.pipeline(
                FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED),
                        "Contrato de arrendamiento, no es factura ni albarán"),
                PersistenceFixtures.invoiceExtractor()), pdf, "contrato.pdf");
    }

    private static PipelineResult.Completed blank(byte[] pdf) {
        return PersistenceFixtures.completed(PipelineFixtures.pipeline(PersistenceFixtures.invoiceClassifier(),
                PersistenceFixtures.invoiceExtractor()), pdf, "blanco.pdf");
    }

    private JsonNode jsonAt(String expression) {
        return MAPPER.readTree(jdbc.queryForObject("SELECT (" + expression + ")::text FROM document WHERE id = ?",
                String.class, ID_1));
    }

    private String textAt(String expression) {
        return jdbc.queryForObject("SELECT " + expression + " FROM document WHERE id = ?", String.class, ID_1);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    // --- Datos del documento guardado ---

    // Spec: document-persistence / Requirement: Datos del documento guardado / Scenario: Factura guardada
    @Test
    void facturaGuardada() {
        byte[] pdf = PipelineFixtures.invoicePdf();

        save(pdf, PersistenceFixtures.completeInvoice(pdf));

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM document WHERE id = ?", ID_1);
        assertThat(row.get("file_name")).isEqualTo("factura.pdf");
        assertThat(row.get("size_bytes")).isEqualTo((long) pdf.length);
        assertThat(row.get("page_count")).isEqualTo(1);
        assertThat(row.get("status")).isEqualTo("VALID");
        assertThat(row.get("outcome")).isEqualTo("EXTRACTED");
        assertThat(row.get("document_type")).isEqualTo("INVOICE");
        assertThat(((Timestamp) row.get("created_at")).toInstant()).isEqualTo(CREATED_AT);
        assertThat(((Number) row.get("result_format_version")).intValue()).isEqualTo(1);
        byte[] content = jdbc.queryForObject("SELECT content FROM document_content WHERE document_id = ?",
                byte[].class, ID_1);
        assertThat(content).isEqualTo(pdf);
        assertThat(jdbc.queryForObject("SELECT pg_typeof(result)::text FROM document WHERE id = ?", String.class,
                ID_1)).isEqualTo("jsonb");
    }

    // Spec: document-persistence / Requirement: Datos del documento guardado / Scenario: Documento ambiguo sin nombre
    @Test
    void documentoAmbiguoSinNombre() {
        byte[] pdf = TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77");

        save(pdf, ambiguous(pdf));

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM document WHERE id = ?", ID_1);
        assertThat(row.get("file_name")).isNull();
        assertThat(row.get("document_type")).isNull();
        assertThat(row.get("status")).isEqualTo("NEEDS_REVIEW");
        assertThat(row.get("outcome")).isEqualTo("AMBIGUOUS");
    }

    // --- Formato del resultado guardado ---

    // Spec: document-persistence / Requirement: Formato del resultado guardado / Scenario: Factura con total incoherente
    @Test
    void facturaConTotalIncoherente() {
        byte[] pdf = PipelineFixtures.invoicePdf();

        save(pdf, invoiceWith(pdf, invoiceRaw("total", "180,00", 1, "TOTAL 181,50")));

        assertThat(jsonAt("result->'extraction'->'fields'->'total'"))
                .isEqualTo(MAPPER.readTree("{\"value\": \"180.00\", \"page\": 1, \"quote\": \"TOTAL 181,50\"}"));
        assertThat(textAt("result->'extraction'->'fields'->'taxableBase'->>'value'")).isEqualTo("150.00");
        assertThat(jsonAt("result->'extraction'->'fields'->'series'"))
                .isEqualTo(MAPPER.readTree("{\"value\": null, \"page\": null, \"quote\": null}"));
        assertThat(jsonAt("result->'validation'->'findings'")).isEqualTo(MAPPER.readTree(
                "[{\"code\": \"TOTAL_INCOHERENTE\", \"severity\": \"ERROR\", \"path\": \"total\","
                        + " \"args\": [\"180.00\", \"181.50\"]}]"));
    }

    // Spec: document-persistence / Requirement: Formato del resultado guardado / Scenario: Páginas, avisos e incidencias de formato
    @Test
    void paginasAvisosEIncidenciasDeFormato() {
        byte[] pdf = invoiceWithScannedSecondPage();

        save(pdf, invoiceWith(pdf, invoiceRaw("issueDate", "31/02/2026", 1, "Fecha: 27/11/2026")));

        assertThat(textAt("result->'processing'->'pages'->0->>'text'")).contains("FACTURA Nº F-2026/001");
        assertThat(textAt("result->'processing'->'pages'->1->>'source'")).isEqualTo("EMPTY");
        assertThat(jsonAt("result->'processing'->'ocrPages'")).isEqualTo(MAPPER.readTree("[2]"));
        JsonNode warnings = jsonAt("result->'processing'->'warnings'");
        assertThat(warnings.size()).isEqualTo(1);
        assertThat(warnings.get(0).get("code").stringValue()).isEqualTo("OCR_UNAVAILABLE");
        assertThat(warnings.get(0).get("page").intValue()).isEqualTo(2);
        assertThat(warnings.get(0).get("args")).isEqualTo(MAPPER.readTree("[\"2\"]"));
        assertThat(jsonAt("result->'extraction'->'formatIssues'")).isEqualTo(MAPPER.readTree(
                "[{\"path\": \"issueDate\", \"rawValue\": \"31/02/2026\", \"page\": 1,"
                        + " \"quote\": \"Fecha: 27/11/2026\"}]"));
    }

    // Spec: document-persistence / Requirement: Formato del resultado guardado / Scenario: Albarán con número y booleano
    @Test
    void albaranConNumeroYBooleano() {
        byte[] pdf = PipelineFixtures.deliveryNotePdf();

        save(pdf, deliveryNote(pdf));

        JsonNode packageCount = jsonAt("result->'extraction'->'fields'->'packageCount'");
        assertThat(packageCount).isEqualTo(MAPPER.readTree("{\"value\": 3, \"page\": 1, \"quote\": \"Bultos: 3\"}"));
        assertThat(packageCount.get("value").isIntegralNumber()).isTrue();
        JsonNode signature = jsonAt("result->'extraction'->'fields'->'receiptSignaturePresent'->'value'");
        assertThat(signature.isBoolean()).isTrue();
        assertThat(signature.booleanValue()).isTrue();
        assertThat(textAt("result->'extraction'->'fields'->'date'->>'value'")).isEqualTo("2026-11-03");
        assertThat(textAt("result->'extraction'->'fields'->'totalWeight'->>'value'")).isEqualTo("12.5");
    }

    // Spec: document-persistence / Requirement: Formato del resultado guardado / Scenario: Documento sin texto
    @Test
    void documentoSinTexto() {
        byte[] pdf = TestPdfs.blank(2);

        save(pdf, blank(pdf));

        assertThat(textAt("jsonb_typeof(result->'classification')")).isEqualTo("null");
        assertThat(textAt("jsonb_typeof(result->'extraction')")).isEqualTo("null");
        assertThat(textAt("jsonb_typeof(result->'validation')")).isEqualTo("null");
        assertThat(textAt("jsonb_array_length(result->'processing'->'warnings')::text")).isEqualTo("3");
    }

    // Spec: document-persistence / Requirement: Formato del resultado guardado / Scenario: Versión de formato desconocida
    @Test
    void versionDeFormatoDesconocida() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        save(pdf, PersistenceFixtures.completeInvoice(pdf));
        jdbc.update("UPDATE document SET result_format_version = 99");

        assertThatThrownBy(() -> repository.findById(ID_1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("99");
    }

    // Spec: document-persistence / Requirement: Formato del resultado guardado / Scenario: Propiedad desconocida en el resultado
    @Test
    void propiedadDesconocidaEnElResultado() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        save(pdf, PersistenceFixtures.completeInvoice(pdf));
        jdbc.update("UPDATE document SET result = jsonb_set(result, '{processing,extra}', '1')");

        assertThatThrownBy(() -> repository.findById(ID_1)).isInstanceOf(IllegalStateException.class);
    }

    // Spec: document-persistence / Requirement: Formato del resultado guardado / Scenario: Propiedad obligatoria ausente en el resultado
    @Test
    void propiedadObligatoriaAusenteEnElResultado() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        NewDocument saved = save(pdf, PersistenceFixtures.completeInvoice(pdf));
        jdbc.update("UPDATE document SET result = result #- '{processing,durationNanos}'");

        assertThatThrownBy(() -> repository.findById(ID_1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> repository.findBySha256(saved.sha256())).isInstanceOf(IllegalStateException.class);
    }

    // Spec: document-persistence / Requirement: Formato del resultado guardado
    @Test
    void campoObligatorioDeUnaHojaAusente() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        save(pdf, PersistenceFixtures.completeInvoice(pdf));
        jdbc.update("UPDATE document SET result = result #- '{extraction,fields,total,quote}'");

        assertThatThrownBy(() -> repository.findById(ID_1)).isInstanceOf(IllegalStateException.class);
    }

    // --- Lectura sin pérdida ---

    // Spec: document-persistence / Requirement: Lectura sin pérdida / Scenario: Ida y vuelta de cada tipo de resultado
    @Test
    void idaYVueltaDeCadaTipoDeResultado() {
        byte[] invoice = PipelineFixtures.invoicePdf();
        byte[] incoherent = PipelineFixtures.invoicePdf();
        byte[] twoPages = invoiceWithScannedSecondPage();
        byte[] note = PipelineFixtures.deliveryNotePdf();
        byte[] contract = TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL");
        byte[] doubtful = TestPdfs.nativeText("ALBARÁN-FACTURA Nº 77");
        byte[] blank = TestPdfs.blank(2);
        Map<byte[], PipelineResult.Completed> cases = new java.util.LinkedHashMap<>();
        cases.put(invoice, PersistenceFixtures.completeInvoice(invoice));
        cases.put(incoherent, invoiceWith(incoherent, invoiceRaw("total", "180,00", 1, "TOTAL 181,50")));
        cases.put(twoPages, invoiceWith(twoPages, invoiceRaw("issueDate", "31/02/2026", 1, "Fecha: 27/11/2026")));
        cases.put(note, deliveryNote(note));
        cases.put(contract, unsupported(contract));
        cases.put(doubtful, ambiguous(doubtful));
        cases.put(blank, blank(blank));

        cases.forEach((pdf, result) -> {
            jdbc.execute("TRUNCATE document CASCADE");
            NewDocument saved = save(pdf, result);

            StoredDocument byId = repository.findById(ID_1).orElseThrow();
            StoredDocument bySha = repository.findBySha256(saved.sha256()).orElseThrow();

            for (StoredDocument found : List.of(byId, bySha)) {
                assertThat(found.result()).as(result.outcome().name()).isEqualTo(result);
                assertThat(found.id()).isEqualTo(saved.id());
                assertThat(found.sha256()).isEqualTo(saved.sha256());
                assertThat(found.createdAt()).isEqualTo(saved.createdAt());
            }
        });
    }

    // Spec: document-persistence / Requirement: Lectura sin pérdida / Scenario: Importe con muchas cifras
    @Test
    void importeConMuchasCifras() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        save(pdf, invoiceWith(pdf, invoiceRaw("total", "1.234.567.890,12", 1, "TOTAL 181,50")));

        InvoiceExtraction extraction = (InvoiceExtraction) repository.findById(ID_1).orElseThrow().result()
                .extraction().orElseThrow();

        assertThat(extraction.total().value()).isEqualTo(new BigDecimal("1234567890.12"));
        assertThat(extraction.total().value().scale()).isEqualTo(2);
    }

    // Spec: document-persistence / Requirement: Lectura sin pérdida / Scenario: Documento inexistente
    @Test
    void documentoInexistente() {
        assertThat(repository.findById(UUID.fromString("3f2b8c1e-0000-4000-8000-000000000000"))).isEmpty();
        assertThat(repository.findBySha256("0".repeat(64))).isEmpty();
    }

    // Spec: document-persistence / Requirement: Lectura sin pérdida
    @Test
    void lasBusquedasNoLeenElContenido() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        NewDocument saved = save(pdf, PersistenceFixtures.completeInvoice(pdf));
        RecordingStatementInspector.clear();

        repository.findById(ID_1).orElseThrow();
        repository.findBySha256(saved.sha256()).orElseThrow();

        List<String> statements = RecordingStatementInspector.statements();
        assertThat(statements).isNotEmpty();
        assertThat(statements).noneMatch(sql -> sql.toLowerCase(java.util.Locale.ROOT).contains("document_content"));
    }

    // --- Llamadas al LLM guardadas ---

    // Spec: document-persistence / Requirement: Llamadas al LLM guardadas / Scenario: Clasificación y extracción
    @Test
    void clasificacionYExtraccion() {
        byte[] pdf = PipelineFixtures.invoicePdf();

        save(pdf, PersistenceFixtures.completeInvoice(pdf));

        List<Map<String, Object>> rows = jdbc.queryForList("SELECT position, stage, provider, model, prompt_version,"
                + " input_tokens, output_tokens, latency_millis, estimated_cost_usd FROM llm_call ORDER BY position");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).values()).containsExactly(0, "CLASSIFICATION", "anthropic", "claude-haiku-5-5",
                "classification/v1", 1000L, 50L, 800L, new BigDecimal("0.000125"));
        assertThat(rows.get(1).values()).containsExactly(1, "EXTRACTION", "anthropic", "claude-opus-5-5",
                "invoice/v1", 1200L, 350L, 2300L, new BigDecimal("0.0118"));
        BigDecimal sum = jdbc.queryForObject("SELECT sum(estimated_cost_usd) FROM llm_call", BigDecimal.class);
        assertThat(sum).isEqualByComparingTo("0.011925");
    }

    // Spec: document-persistence / Requirement: Llamadas al LLM guardadas / Scenario: Coste desconocido
    @Test
    void costeDesconocido() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        ExtractionMetadata m = PipelineFixtures.CLASSIFICATION_METADATA;
        ExtractionMetadata withoutCost = new ExtractionMetadata(m.provider(), m.model(), m.promptVersion(),
                m.inputTokens(), m.outputTokens(), m.latencyMillis(), null);
        PipelineResult.Completed result = PersistenceFixtures.completed(PipelineFixtures.pipeline(
                FakeDocumentClassifier.returning(List.of(DocumentType.INVOICE), PipelineFixtures.INVOICE_REASON)
                        .withMetadata(withoutCost),
                PersistenceFixtures.invoiceExtractor()), pdf, "factura.pdf");

        save(pdf, result);

        assertThat(jdbc.queryForObject("SELECT estimated_cost_usd FROM llm_call WHERE position = 0",
                BigDecimal.class)).isNull();
        var usage = repository.findById(ID_1).orElseThrow().result().usage();
        assertThat(usage.totalEstimatedCostUsd()).isNull();
        assertThat(usage.totalInputTokens()).isEqualTo(2200);
        assertThat(usage.totalOutputTokens()).isEqualTo(400);
    }

    // Spec: document-persistence / Requirement: Llamadas al LLM guardadas / Scenario: Sin llamadas
    @Test
    void sinLlamadas() {
        byte[] pdf = TestPdfs.blank(2);

        save(pdf, blank(pdf));

        assertThat(count("llm_call")).isZero();
        assertThat(count("document")).isEqualTo(1);
    }

    // --- Un documento por SHA-256 ---

    // Spec: document-persistence / Requirement: Un documento por SHA-256 / Scenario: Mismo hash con otro id
    @Test
    void mismoHashConOtroId() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        PipelineResult.Completed result = PersistenceFixtures.completeInvoice(pdf);
        save(ID_1, pdf, result);

        assertThatThrownBy(() -> save(ID_2, pdf, result)).isInstanceOf(DuplicateDocumentException.class);

        assertThat(count("document")).isEqualTo(1);
        assertThat(count("document_content")).isEqualTo(1);
        assertThat(count("llm_call")).isEqualTo(2);
    }

    // Spec: document-persistence / Requirement: Un documento por SHA-256 / Scenario: Mismo id con otro hash
    @Test
    void mismoIdConOtroHash() {
        byte[] pdf = PipelineFixtures.invoicePdf();
        save(ID_1, pdf, PersistenceFixtures.completeInvoice(pdf));
        byte[] note = PipelineFixtures.deliveryNotePdf();

        assertThatThrownBy(() -> save(ID_1, note, deliveryNote(note)))
                .isInstanceOf(RuntimeException.class)
                .isNotInstanceOf(DuplicateDocumentException.class);

        assertThat(count("document")).isEqualTo(1);
    }
}
