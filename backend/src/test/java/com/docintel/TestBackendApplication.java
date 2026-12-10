package com.docintel;

import org.springframework.boot.SpringApplication;

/**
 * Arranca la aplicación para desarrollar sin Docker Compose, contra un PostgreSQL de Testcontainers efímero (los datos
 * se pierden al pararla). Se lanza desde {@code backend/} con
 * {@code ./mvnw spring-boot:test-run -Dstart-class=com.docintel.TestBackendApplication} (el {@code pom.xml} fija
 * {@code start-class} en la demo); necesita Docker.
 */
public class TestBackendApplication {

    public static void main(String[] args) {
        SpringApplication.from(BackendApplication::main).with(PostgresTestcontainerConfiguration.class).run(args);
    }
}
