package com.docintel.document.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Esquema creado por Flyway sobre el PostgreSQL de Testcontainers compartido, con el contexto completo. */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = "docintel.extraction.claude.api-key=")
class SchemaMigrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Environment environment;

    // Spec: document-persistence / Requirement: Esquema creado por Flyway / Scenario: Migración sobre una base vacía
    @Test
    void migracionSobreUnaBaseVacia() {
        List<Map<String, Object>> history = jdbc.queryForList(
                "SELECT version, success FROM flyway_schema_history WHERE version IS NOT NULL"
                        + " ORDER BY installed_rank");
        assertThat(history).hasSize(2);
        assertThat(history).extracting(row -> row.get("version")).containsExactly("1", "2");
        assertThat(history).extracting(row -> row.get("success")).containsExactly(true, true);

        List<String> tables = jdbc.queryForList("SELECT table_name FROM information_schema.tables"
                + " WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'", String.class);
        assertThat(tables).contains("document", "document_content", "llm_call", "review_action");

        Integer unique = jdbc.queryForObject("SELECT count(*) FROM information_schema.table_constraints tc"
                + " JOIN information_schema.constraint_column_usage ccu"
                + " ON tc.constraint_name = ccu.constraint_name AND tc.table_schema = ccu.table_schema"
                + " WHERE tc.table_name = 'document' AND tc.constraint_type = 'UNIQUE'"
                + " AND tc.constraint_name = 'uk_document_sha256' AND ccu.column_name = 'sha256'", Integer.class);
        assertThat(unique).isEqualTo(1);

        assertThat(columnType("document", "result")).isEqualTo("jsonb");
        assertThat(columnType("document_content", "content")).isEqualTo("bytea");
    }

    // Spec: document-persistence / Requirement: Esquema creado por Flyway / Scenario: Configuración de JPA
    @Test
    void configuracionDeJpa() {
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(environment.getProperty("spring.jpa.open-in-view")).isEqualTo("false");
    }

    private String columnType(String table, String column) {
        return jdbc.queryForObject("SELECT udt_name FROM information_schema.columns"
                + " WHERE table_schema = current_schema() AND table_name = ? AND column_name = ?",
                String.class, table, column);
    }
}
