package com.docintel;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * PostgreSQL de Testcontainers compartido por todos los tests de contexto completo: un único contenedor estático que
 * cada test importa con {@code @ImportTestcontainers(PostgresTestcontainer.class)}. {@link ServiceConnection} rellena
 * la URL, el usuario y la contraseña del {@code DataSource}; Flyway aplica las migraciones al arrancar el contexto.
 *
 * <p>Exige el daemon de Docker: {@code ./mvnw verify} falla con un error claro si no está arrancado.
 */
public interface PostgresTestcontainer {

    /** Imagen de PostgreSQL, igual a la del servicio {@code postgres} de {@code compose.yaml}. */
    String IMAGE = "postgres:17.12-alpine";

    @ServiceConnection
    PostgreSQLContainer POSTGRES = new PostgreSQLContainer(IMAGE);
}
