package com.docintel;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;

/**
 * Configuración de test que importa el PostgreSQL de {@link PostgresTestcontainer}. La usa
 * {@link TestBackendApplication} para arrancar la aplicación sin Docker Compose.
 */
@TestConfiguration(proxyBeanMethods = false)
@ImportTestcontainers(PostgresTestcontainer.class)
public class PostgresTestcontainerConfiguration {
}
