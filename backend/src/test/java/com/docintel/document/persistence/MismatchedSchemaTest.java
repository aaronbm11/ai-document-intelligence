package com.docintel.document.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.BackendApplication;
import com.docintel.PostgresTestcontainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Con un contenedor PostgreSQL propio (para no romper el compartido): se aplican las migraciones, se
 * borra {@code llm_call.prompt_version} y el contexto completo no arranca, porque Hibernate valida el esquema
 * ({@code ddl-auto=validate}).
 */
class MismatchedSchemaTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresTestcontainer.IMAGE);

    @BeforeAll
    static void startAndBreakSchema() throws Exception {
        POSTGRES.start();
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load().migrate();
        try (Connection connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()); Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE llm_call DROP COLUMN prompt_version");
        }
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    // Spec: document-persistence / Requirement: Esquema creado por Flyway / Scenario: Esquema que no coincide con las entidades
    @Test
    void esquemaQueNoCoincideConLasEntidades() {
        SpringApplicationBuilder application = new SpringApplicationBuilder(BackendApplication.class)
                .web(WebApplicationType.NONE);
        // Argumentos de línea de órdenes: tienen prioridad sobre application.properties.
        String[] args = {"--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--docintel.extraction.claude.api-key="};

        assertThatThrownBy(() -> application.run(args).close())
                .satisfies(error -> assertThat(causeMessages(error)).contains("prompt_version"));
    }

    private static String causeMessages(Throwable error) {
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append('\n');
        }
        return messages.toString();
    }
}
