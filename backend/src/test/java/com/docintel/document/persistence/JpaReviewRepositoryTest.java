package com.docintel.document.persistence;

import static com.docintel.document.PersistenceFixtures.CREATED_AT;
import static com.docintel.document.PersistenceFixtures.ID_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.PostgresTestcontainer;
import com.docintel.document.DocumentRepository;
import com.docintel.document.NewDocument;
import com.docintel.document.PersistenceFixtures;
import com.docintel.document.PipelineFixtures;
import com.docintel.document.PipelineResult;
import com.docintel.review.AppliedChange;
import com.docintel.review.ChangeOperation;
import com.docintel.review.ReviewAction;
import com.docintel.review.ReviewActionType;
import com.docintel.review.ReviewRecord;
import com.docintel.review.ReviewRepository;
import com.docintel.review.ReviewStatus;
import com.docintel.review.ReviewVersionConflictException;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * El adaptador JPA de la revisión sobre el PostgreSQL de Testcontainers compartido, con la factura completa guardada en
 * cada test. Ningún test llama a un LLM real.
 */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = "docintel.extraction.claude.api-key=")
class JpaReviewRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-12-09T09:30:00.123456Z");

    @Autowired
    private DocumentRepository documents;

    @Autowired
    private ReviewRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    private PipelineResult.Completed result;

    @BeforeEach
    void saveInvoice() throws Exception {
        jdbc.execute("TRUNCATE document CASCADE");
        byte[] pdf = PipelineFixtures.invoicePdf();
        result = PersistenceFixtures.completeInvoice(pdf);
        documents.save(new NewDocument(ID_1,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pdf)), CREATED_AT, pdf, result));
    }

    private static ReviewAction correction(int version) {
        Map<String, String> removed = new LinkedHashMap<>();
        removed.put("description", "Portes");
        removed.put("quantity", null);
        removed.put("unitPrice", null);
        removed.put("amount", null);
        return new ReviewAction(version, ReviewActionType.CORRECTION, "Ana López", null, NOW, List.of(
                new AppliedChange(ChangeOperation.SET, "dueDate", "2026-12-27", null, null),
                new AppliedChange(ChangeOperation.ADD, "lines", null, null, null),
                new AppliedChange(ChangeOperation.REMOVE, "lines[2]", null, null, removed)));
    }

    private static ReviewAction rejection(int version) {
        return new ReviewAction(version, ReviewActionType.REJECTION, "Luis Gil", "Duplicada", NOW, List.of());
    }

    private static ReviewAction approval(int version) {
        return new ReviewAction(version, ReviewActionType.APPROVAL, "Ana López", null, NOW, List.of());
    }

    private String resultHash() {
        return jdbc.queryForObject("SELECT md5(result::text) FROM document WHERE id = ?", String.class, ID_1);
    }

    // Spec: document-persistence / Requirement: Acciones de revisión guardadas / Scenario: Ida y vuelta de las acciones
    @Test
    void idaYVueltaDeLasAcciones() {
        String hash = resultHash();

        repository.append(ID_1, 0, correction(1), ReviewStatus.NOT_REQUIRED);
        repository.append(ID_1, 1, rejection(2), ReviewStatus.REJECTED);

        ReviewRecord saved = repository.find(ID_1).orElseThrow();
        assertThat(saved.history()).isEqualTo(List.of(correction(1), rejection(2)));
        assertThat(saved.status()).isEqualTo(ReviewStatus.REJECTED);
        assertThat(saved.version()).isEqualTo(2);
        assertThat(saved.extraction()).isEqualTo(result.extraction());
        assertThat(saved.validation()).isEqualTo(result.validation());
        assertThat(saved.pageTexts()).isEqualTo(result.processing().pageTexts());
        List<String> changes = jdbc.queryForList("SELECT changes::text FROM review_action ORDER BY version",
                String.class);
        assertThat(changes).hasSize(2);
        JsonNode first = JsonMapper.builder().build().readTree(changes.getFirst());
        assertThat(first.size()).isEqualTo(3);
        assertThat(first.valueStream()).allSatisfy(change -> assertThat(change.propertyNames())
                .containsExactlyInAnyOrder("op", "path", "previousValue", "newValue", "removedEntry"));
        assertThat(changes.get(1)).isNull();
        assertThat(resultHash()).isEqualTo(hash);
    }

    // Spec: document-persistence / Requirement: Acciones de revisión guardadas
    @Test
    void unaVersionQueNoEsLaEsperadaNoEscribeNada() {
        repository.append(ID_1, 0, correction(1), ReviewStatus.PENDING);

        for (int expected : new int[] {0, 2}) {
            assertThatThrownBy(() -> repository.append(ID_1, expected, approval(expected + 1), ReviewStatus.APPROVED))
                    .isInstanceOf(ReviewVersionConflictException.class);
        }

        ReviewRecord saved = repository.find(ID_1).orElseThrow();
        assertThat(saved.version()).isEqualTo(1);
        assertThat(saved.status()).isEqualTo(ReviewStatus.PENDING);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM review_action", Integer.class)).isEqualTo(1);
        assertThat(repository.find(UUID.fromString("3f2b8c1e-0000-4000-8000-000000000000"))).isEmpty();
    }

    // Spec: document-persistence / Requirement: Acciones de revisión guardadas
    @Test
    void unosCambiosGuardadosConOtraFormaNoSeLeen() {
        repository.append(ID_1, 0, correction(1), ReviewStatus.NOT_REQUIRED);
        jdbc.update("UPDATE review_action SET changes = changes #- '{0,newValue}'");

        assertThatThrownBy(() -> repository.find(ID_1)).isInstanceOf(IllegalStateException.class);
    }

    // Spec: document-persistence / Requirement: Acciones de revisión guardadas / Scenario: Dos acciones simultáneas
    @Test
    void dosAccionesSimultaneas() throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(2);
        List<Throwable> failures = new ArrayList<>();
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            List<Future<?>> actions;
            try (PreparedStatement lock = blocker.prepareStatement(
                    "SELECT id FROM document WHERE id = ? FOR UPDATE")) {
                lock.setObject(1, ID_1);
                lock.executeQuery();
                actions = List.of(
                        threads.submit(() -> repository.append(ID_1, 0, approval(1), ReviewStatus.APPROVED)),
                        threads.submit(() -> repository.append(ID_1, 0, rejection(1), ReviewStatus.REJECTED)));
                waitForTwoBlockedSessions();
            } finally {
                blocker.rollback();
                blocker.setAutoCommit(true);
            }
            for (Future<?> action : actions) {
                try {
                    action.get(30, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    failures.add(e.getCause());
                }
            }
        } finally {
            threads.shutdownNow();
        }

        assertThat(failures).singleElement().isInstanceOf(ReviewVersionConflictException.class);
        Map<String, Object> row = jdbc.queryForMap("SELECT review_status, review_version FROM document WHERE id = ?",
                ID_1);
        assertThat(row.get("review_version")).isEqualTo(1);
        List<String> types = jdbc.queryForList("SELECT type FROM review_action", String.class);
        assertThat(types).hasSize(1);
        assertThat(row.get("review_status")).isEqualTo(types.getFirst().equals("APPROVAL") ? "APPROVED" : "REJECTED");
    }

    /** Espera, con un límite de tiempo, a que las dos acciones estén bloqueadas en PostgreSQL. */
    private void waitForTwoBlockedSessions() {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        int blocked;
        do {
            assertThat(System.nanoTime()).as("las dos acciones no se han bloqueado a tiempo").isLessThan(deadline);
            blocked = jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity"
                    + " WHERE datname = current_database() AND wait_event_type = 'Lock'", Integer.class);
        } while (blocked != 2);
    }
}
