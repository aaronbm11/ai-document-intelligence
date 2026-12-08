package com.docintel;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * «Los ficheros de despliegue» ({@code compose.yaml}, {@code backend/Dockerfile}, {@code backend/.dockerignore},
 * {@code .env.example} y {@code .gitignore}), leídos desde {@code ..} (los tests se ejecutan en {@code backend/}).
 * {@code compose.yaml} se interpreta como YAML con SnakeYAML. No arranca Docker.
 */
class LocalDeploymentFilesTest {

    private static final Path ROOT = Path.of("..");
    private static final Pattern FROM = Pattern.compile("^FROM\\s+(\\S+)(\\s+AS\\s+\\S+)?\\s*$",
            Pattern.CASE_INSENSITIVE);

    private static String read(String path) throws IOException {
        return Files.readString(ROOT.resolve(path), StandardCharsets.UTF_8);
    }

    private static List<String> lines(String path) throws IOException {
        return Files.readAllLines(ROOT.resolve(path), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> compose() throws IOException {
        return (Map<String, Object>) new Yaml().load(read("compose.yaml"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> service(String name) throws IOException {
        return (Map<String, Object>) ((Map<String, Object>) compose().get("services")).get(name);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> environment(Map<String, Object> service) {
        return (Map<String, Object>) service.get("environment");
    }

    // Spec: local-deployment / Requirement: Servicio PostgreSQL / Scenario: Definición del servicio postgres
    @Test
    @SuppressWarnings("unchecked")
    void definicionDelServicioPostgres() throws IOException {
        Map<String, Object> postgres = service("postgres");

        assertThat((String) postgres.get("image")).matches("^postgres:\\d+\\.\\d+(-[a-z0-9]+)?$")
                .isEqualTo(PostgresTestcontainer.IMAGE);
        assertThat(String.valueOf(((Map<String, Object>) postgres.get("healthcheck")).get("test")))
                .contains("pg_isready");
        assertThat((List<String>) postgres.get("volumes")).contains("pgdata:/var/lib/postgresql/data");
        assertThat((Map<String, Object>) compose().get("volumes")).containsKey("pgdata");
        assertThat(postgres).doesNotContainKey("ports");
        Map<String, Object> environment = environment(postgres);
        assertThat((String) environment.get("POSTGRES_DB")).startsWith("${POSTGRES_DB:?");
        assertThat((String) environment.get("POSTGRES_USER")).startsWith("${POSTGRES_USER:?");
        assertThat((String) environment.get("POSTGRES_PASSWORD")).startsWith("${POSTGRES_PASSWORD:?");
    }

    // Spec: local-deployment / Requirement: Imagen del backend / Scenario: Contenido del Dockerfile
    @Test
    void contenidoDelDockerfile() throws IOException {
        List<String> lines = lines("backend/Dockerfile");

        List<String> images = lines.stream().map(String::strip).map(FROM::matcher).filter(Matcher::matches)
                .map(matcher -> matcher.group(1)).toList();
        assertThat(images).hasSizeGreaterThanOrEqualTo(2);
        for (String image : images) {
            assertThat(image).as(image).contains(":");
            String tag = image.substring(image.lastIndexOf(':') + 1);
            assertThat(tag).as(image).containsPattern("\\d").isNotEqualTo("latest");
        }
        String last = images.getLast();
        assertThat(last).startsWith("eclipse-temurin:");
        assertThat(last.substring(last.indexOf(':') + 1)).contains("21").contains("jre");

        assertThat(lines).anySatisfy(line -> assertThat(line).contains("tesseract-ocr ").contains("tesseract-ocr-spa"));
        List<String> users = lines.stream().map(String::strip).filter(line -> line.startsWith("USER ")).toList();
        assertThat(users).isNotEmpty();
        assertThat(users.getLast().substring("USER ".length()).strip()).isNotIn("root", "0");
        assertThat(lines).noneMatch(line -> line.contains("ANTHROPIC_API_KEY") || line.contains("POSTGRES_PASSWORD")
                || line.contains("SPRING_DATASOURCE_PASSWORD") || line.contains("sk-ant"));
    }

    // Spec: local-deployment / Requirement: Imagen del backend / Scenario: Ficheros excluidos del contexto de construcción
    @Test
    void ficherosExcluidosDelContextoDeConstruccion() throws IOException {
        List<String> entries = lines("backend/.dockerignore").stream().map(String::strip)
                .map(line -> line.endsWith("/") ? line.substring(0, line.length() - 1) : line).toList();

        assertThat(entries).contains(".env", "target", ".git");
    }

    // Spec: local-deployment / Requirement: Red de la demo / Scenario: Puerto y dirección en los ficheros
    @Test
    void puertoYDireccionEnLosFicheros() throws IOException {
        Map<String, Object> backend = service("backend");

        assertThat(environment(backend).get("SERVER_ADDRESS")).isEqualTo("0.0.0.0");
        assertThat(backend.get("ports")).isEqualTo(List.of("127.0.0.1:8080:8080"));
        assertThat(Files.readAllLines(Path.of("src/main/resources/application.properties"), StandardCharsets.UTF_8))
                .contains("server.address=127.0.0.1");
        assertThat(read("backend/Dockerfile")).doesNotContain("SERVER_ADDRESS");
    }

    // Spec: local-deployment / Requirement: Clave del LLM en tiempo de ejecución / Scenario: Clave en compose.yaml
    @Test
    @SuppressWarnings("unchecked")
    void claveEnComposeYaml() throws IOException {
        assertThat(environment(service("backend")).get("ANTHROPIC_API_KEY")).isEqualTo("${ANTHROPIC_API_KEY:-}");
        ((Map<String, Object>) compose().get("services")).forEach((name, definition) ->
                assertThat((Map<String, Object>) definition).as(name).doesNotContainKey("env_file"));
    }

    // Spec: local-deployment / Requirement: Orden de arranque y conexión a la base de datos / Scenario: Dependencia y conexión en compose.yaml
    @Test
    @SuppressWarnings("unchecked")
    void dependenciaYConexionEnComposeYaml() throws IOException {
        Map<String, Object> backend = service("backend");

        Map<String, Object> dependsOn = (Map<String, Object>) backend.get("depends_on");
        assertThat(((Map<String, Object>) dependsOn.get("postgres")).get("condition")).isEqualTo("service_healthy");
        Map<String, Object> environment = environment(backend);
        assertThat((String) environment.get("SPRING_DATASOURCE_URL"))
                .startsWith("jdbc:postgresql://postgres:5432/${POSTGRES_DB");
        assertThat((String) environment.get("SPRING_DATASOURCE_USERNAME")).startsWith("${POSTGRES_USER");
        assertThat((String) environment.get("SPRING_DATASOURCE_PASSWORD")).startsWith("${POSTGRES_PASSWORD");
    }

    // Spec: local-deployment / Requirement: Secretos fuera del repositorio y de la imagen / Scenario: .env.example y .gitignore
    @Test
    void envExampleYGitignore() throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : lines(".env.example")) {
            String stripped = line.strip();
            if (stripped.isEmpty() || stripped.startsWith("#")) {
                continue;
            }
            int equals = stripped.indexOf('=');
            assertThat(equals).as(line).isPositive();
            values.put(stripped.substring(0, equals), stripped.substring(equals + 1));
        }

        assertThat(values).containsOnlyKeys("POSTGRES_DB", "POSTGRES_USER", "POSTGRES_PASSWORD", "ANTHROPIC_API_KEY");
        assertThat(values.get("POSTGRES_DB")).isNotBlank();
        assertThat(values.get("POSTGRES_USER")).isNotBlank();
        assertThat(values.get("POSTGRES_PASSWORD")).isNotBlank();
        assertThat(values.get("ANTHROPIC_API_KEY")).isEmpty();
        assertThat(read(".env.example")).doesNotContain("sk-ant");
        assertThat(lines(".gitignore")).contains(".env", "!.env.example");
    }

    // Spec: local-deployment / Requirement: Prueba de humo sin LLM real / Scenario: Sin nombres de contenedor fijos
    @Test
    @SuppressWarnings("unchecked")
    void sinNombresDeContenedorFijos() throws IOException {
        Map<String, Object> services = (Map<String, Object>) compose().get("services");

        assertThat(services).isNotEmpty();
        services.forEach((name, definition) ->
                assertThat((Map<String, Object>) definition).as(name).doesNotContainKey("container_name"));
    }

    // Spec: local-deployment / Requirement: Puerto propio de la prueba de humo / Scenario: Ficheros de la prueba de humo
    @Test
    void ficherosDeLaPruebaDeHumo() throws IOException {
        // Como nodos y no como objetos: SnakeYAML no sabe construir la etiqueta !override de Compose.
        Node root = new Yaml().compose(new StringReader(read("scripts/smoke/compose.smoke.yaml")));
        Node ports = onlyValue(onlyValue(onlyValue(root, "services"), "backend"), "ports");
        String script = read("scripts/smoke-compose.sh");

        assertThat(ports.getTag().getValue()).isEqualTo("!override");
        assertThat(((SequenceNode) ports).getValue()).singleElement().isInstanceOfSatisfying(ScalarNode.class,
                port -> assertThat(port.getValue()).isEqualTo("127.0.0.1:18080:8080"));
        assertThat(script).contains("-f compose.yaml -f \"$SMOKE_DIR/compose.smoke.yaml\"")
                .doesNotContain("127.0.0.1:8080", "127.0.0.1/8080");
    }

    /** Valor de la única clave de un mapa, que tiene que ser {@code key}. */
    private static Node onlyValue(Node map, String key) {
        List<NodeTuple> entries = ((MappingNode) map).getValue();
        assertThat(entries).hasSize(1);
        assertThat(((ScalarNode) entries.getFirst().getKeyNode()).getValue()).isEqualTo(key);
        return entries.getFirst().getValueNode();
    }
}
