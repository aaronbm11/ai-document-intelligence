package com.docintel.evaluation.app;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * Arranque de {@link EvaluationApplication} en los tests. Antes de arrancar comprueba que {@code base-url} apunta al
 * bucle local ({@code http://127.0.0.1}), para que ningún test pueda llamar a la API real.
 */
final class EvaluationAppTestSupport {

    static final String BASE_URL = "docintel.extraction.claude.base-url";

    private EvaluationAppTestSupport() {}

    /**
     * Arranca el contexto con las propiedades y los argumentos dados.
     *
     * @throws IllegalStateException si {@code base-url} falta o no empieza por {@code http://127.0.0.1}
     */
    static ConfigurableApplicationContext start(Map<String, Object> properties, String... args) {
        Object baseUrl = properties.get(BASE_URL);
        if (!(baseUrl instanceof String url) || !(url.equals("http://127.0.0.1") || url.startsWith("http://127.0.0.1:")
                || url.startsWith("http://127.0.0.1/"))) {
            throw new IllegalStateException("Los tests de la evaluación necesitan " + BASE_URL
                    + " en http://127.0.0.1 (el servidor HTTP falso local), no " + baseUrl);
        }
        // Por delante de application.properties (que define api-key con ${ANTHROPIC_API_KEY:}), como una propiedad
        // del sistema; las propiedades por defecto del builder quedarían por detrás.
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("evaluation-test",
                new LinkedHashMap<>(properties)));
        return new SpringApplicationBuilder(EvaluationApplication.class)
                .environment(environment)
                .web(WebApplicationType.NONE)
                .profiles(EvaluationApplication.PROFILE)
                .run(args);
    }
}
