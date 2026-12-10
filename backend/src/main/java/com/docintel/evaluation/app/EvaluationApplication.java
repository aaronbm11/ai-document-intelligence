package com.docintel.evaluation.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Profile;

/**
 * Lanzador de la evaluación de modelos (decisión 5 del diseño), solo a mano y desde {@code backend/}:
 * {@code ./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="--run=<id> --phase=pilot"}.
 *
 * <p>Sin autoconfiguración ni servidor web: solo escanea la configuración del procesado de PDF, la del adaptador de
 * Claude y este paquete, así que no crea {@code DataSource}, no ejecuta Flyway y no abre puertos. Arranca con el perfil
 * {@code evaluation} ({@code application-evaluation.properties}: sin reintentos y con 600 s de tiempo máximo).
 */
@SpringBootConfiguration
@ComponentScan(basePackages = {"com.docintel.processing.config", "com.docintel.extraction.adapter.claude.config",
        "com.docintel.evaluation.app"})
@Profile(EvaluationApplication.PROFILE)
public class EvaluationApplication {

    /** Perfil de Spring de la evaluación. */
    public static final String PROFILE = "evaluation";

    public static void main(String[] args) {
        System.exit(SpringApplication.exit(application().run(args)));
    }

    /** Aplicación sin servidor web y con el perfil {@code evaluation}. */
    static SpringApplication application() {
        SpringApplication application = new SpringApplication(EvaluationApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setAdditionalProfiles(PROFILE);
        return application;
    }
}
