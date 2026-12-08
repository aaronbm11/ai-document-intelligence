package com.docintel.document.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.BackendApplication;
import com.docintel.PostgresTestcontainer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Actualización de una demo con datos: un contenedor PostgreSQL propio, con solo V1 aplicada y los documentos de
 * {@code db/v1-documents.sql}, escritos por la versión anterior. Al arrancar la aplicación, Flyway aplica V2.
 */
class MigrationFromV1Test {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresTestcontainer.IMAGE);
    private static final String HASHES = "SELECT md5(result::text) FROM document ORDER BY created_at";

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void startWithV1Documents() throws Exception {
        POSTGRES.start();
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target("1").load().migrate();
        try (Connection connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()); Statement statement = connection.createStatement()) {
            statement.execute(new ClassPathResource("db/v1-documents.sql").getContentAsString(StandardCharsets.UTF_8));
        }
        jdbc = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()));
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    // Spec: document-persistence / Requirement: Migración de los documentos ya guardados / Scenario: Base de datos con documentos de V1
    @Test
    void baseDeDatosConDocumentosDeV1() throws Exception {
        assertThat(jdbc.queryForList("SELECT status FROM document ORDER BY created_at", String.class))
                .containsExactly("VALID", "NEEDS_REVIEW", "UNSUPPORTED", "NEEDS_REVIEW");
        List<String> hashesBefore = jdbc.queryForList(HASHES, String.class);

        try (ConfigurableApplicationContext context = start()) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT review_status, review_version FROM document ORDER BY created_at");
            assertThat(rows).extracting(row -> row.get("review_status"))
                    .containsExactly("NOT_REQUIRED", "PENDING", "NOT_REQUIRED", "PENDING");
            assertThat(rows).extracting(row -> row.get("review_version")).containsOnly(0);
            assertThat(jdbc.queryForList(HASHES, String.class)).isEqualTo(hashesBefore);

            String documents = "http://127.0.0.1:" + context.getEnvironment().getProperty("local.server.port")
                    + "/api/documents/";
            List<String> ids = jdbc.queryForList("SELECT id::text FROM document ORDER BY created_at", String.class);
            for (String id : ids) {
                HttpResponse<String> found = send(HttpRequest.newBuilder(URI.create(documents + id)).GET());
                assertThat(found.statusCode()).as(id).isEqualTo(200);
            }
            HttpResponse<String> corrected = send(HttpRequest.newBuilder(
                            URI.create(documents + ids.get(1) + "/review/corrections"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"version\": 0, \"reviewer\": \"Ana López\","
                            + " \"changes\": [{\"op\": \"SET\", \"path\": \"total\", \"value\": \"181.50\"}]}")));
            assertThat(corrected.statusCode()).isEqualTo(200);
            assertThat(JsonMapper.builder().build().readTree(corrected.body()).at("/review/validation/decision")
                    .stringValue()).isEqualTo("VALID");
        }
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }

    /** La aplicación completa contra el contenedor de este test, en un puerto libre y sin clave del LLM. */
    private static ConfigurableApplicationContext start() {
        // Argumentos de línea de órdenes: tienen prioridad sobre application.properties.
        return new SpringApplicationBuilder(BackendApplication.class).run(
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--server.port=0",
                "--docintel.extraction.claude.api-key=");
    }
}
