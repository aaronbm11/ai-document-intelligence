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
 * {@code .env.example} y {@code .gitignore}), los de la web y los de las pruebas con Docker, leídos desde {@code ..}
 * (los tests se ejecutan en {@code backend/}).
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
        Map<String, Node> services = entries(entries(root, "services").get("services"), "backend", "web");
        String script = read("scripts/smoke-compose.sh");

        assertOnlyPort(services.get("backend"), "127.0.0.1:18080:8080");
        assertOnlyPort(services.get("web"), "127.0.0.1:18081:8080");
        assertThat(script).contains("-f compose.yaml -f \"$SMOKE_DIR/compose.smoke.yaml\"")
                .doesNotContain("127.0.0.1:8080", "127.0.0.1/8080", "127.0.0.1:3000", "127.0.0.1/3000");
    }

    // Spec: local-deployment / Requirement: Imagen de la web / Scenario: Contenido del Dockerfile de la web
    @Test
    void contenidoDelDockerfileDeLaWeb() throws IOException {
        List<String> lines = lines("frontend/Dockerfile").stream().map(String::strip).toList();

        List<String> images = lines.stream().map(FROM::matcher).filter(Matcher::matches)
                .map(matcher -> matcher.group(1)).toList();
        assertThat(lines).filteredOn(line -> line.startsWith("FROM ")).hasSize(2);
        assertThat(images).hasSize(2);
        assertThat(images.getFirst()).containsPattern("^node:\\d+\\.\\d+\\.\\d+-alpine");
        assertThat(images.getLast()).containsPattern("^nginx:\\d+\\.\\d+\\.\\d+-alpine");
        assertThat(lines).anyMatch(line -> line.startsWith("RUN ") && line.contains("npm ci"));
        List<String> users = lines.stream().filter(line -> line.startsWith("USER ")).toList();
        assertThat(users).isNotEmpty();
        assertThat(users.getLast().substring("USER ".length()).strip()).isNotIn("root", "0");
        assertThat(lines).noneMatch(line -> line.contains("ANTHROPIC_API_KEY") || line.contains("POSTGRES_PASSWORD")
                || line.contains("sk-ant"));
        assertThat(lines("frontend/.dockerignore").stream().map(line -> line.strip().replaceFirst("/$", "")))
                .contains(".env", "node_modules", "dist", "e2e");
    }

    // Spec: local-deployment / Requirement: Servicio web en la demo / Scenario: Definición del servicio web
    @Test
    @SuppressWarnings("unchecked")
    void definicionDelServicioWeb() throws IOException {
        Map<String, Object> web = service("web");

        assertThat(web.get("build")).isEqualTo("./frontend");
        assertThat(web.get("ports")).isEqualTo(List.of("127.0.0.1:3000:8080"));
        assertThat((List<String>) web.get("depends_on")).contains("backend");
        assertThat(web).doesNotContainKeys("environment", "env_file", "volumes", "container_name");
    }

    // Spec: local-deployment / Requirement: Proxy de la API en el mismo origen / Scenario: Configuración del proxy
    @Test
    void configuracionDelProxy() throws IOException {
        assertThat(read("frontend/nginx.conf")).contains("proxy_buffering off;", "proxy_request_buffering off;",
                "proxy_read_timeout 1200s;", "client_max_body_size 0;", "resolver 127.0.0.11");
    }

    // Spec: local-deployment / Requirement: Entorno de extremo a extremo sin LLM real / Scenario: Ficheros del entorno
    @Test
    @SuppressWarnings("unchecked")
    void ficherosDelEntornoDeExtremoAExtremo() throws IOException {
        String text = read("frontend/e2e/compose.e2e.yaml");
        // Sin las etiquetas de Compose, que SnakeYAML no sabe construir.
        Map<String, Object> e2e = new Yaml().load(text.replaceAll("ports: !(reset|override)", "ports:"));
        Map<String, Map<String, Object>> services = (Map<String, Map<String, Object>>) e2e.get("services");
        Map<String, Map<String, Object>> networks = (Map<String, Map<String, Object>>) e2e.get("networks");

        assertThat(networks).containsOnlyKeys("default", "puerta");
        assertThat(networks.get("default").get("internal")).isEqualTo(true);
        assertThat(networks.get("puerta")).doesNotContainKey("internal");
        // Un servicio sin networks está solo en default, así que ninguno las cambia en compose.yaml.
        ((Map<String, Map<String, Object>>) compose().get("services")).forEach((name, definition) ->
                assertThat(definition).as(name).doesNotContainKeys("networks", "network_mode"));
        assertThat(services).containsOnlyKeys("backend", "llm", "web");
        services.forEach((name, definition) -> {
            assertThat(definition).as(name).doesNotContainKey("network_mode");
            if (name.equals("web")) {
                assertThat((List<String>) definition.get("networks")).containsExactlyInAnyOrder("default", "puerta");
            } else {
                assertThat(definition).as(name).doesNotContainKey("networks");
            }
        });

        // Las etiquetas quitan los puertos de compose.yaml; sin ellas, Compose los sumaría.
        assertThat(text).contains("ports: !reset []").containsOnlyOnce("ports: !override");
        assertThat(services.get("backend").get("ports")).isEqualTo(List.of());
        assertThat(services.get("llm")).doesNotContainKey("ports");
        assertThat(services.get("web").get("ports")).isEqualTo(List.of("127.0.0.1:28081:8080"));
        assertThat(environment(services.get("backend")).get("ANTHROPIC_API_KEY")).isEqualTo("sk-ant-falsa-e2e");

        assertThat(lines("scripts/e2e.sh")).filteredOn(line -> line.contains("docker compose")).isNotEmpty()
                .allSatisfy(line -> assertThat(line).contains("-p docintel-e2e", "--env-file"));
        assertThat(read("scripts/e2e.sh")).doesNotContain("127.0.0.1:8080", "127.0.0.1:3000");
    }

    /** El servicio solo define {@code ports}, con la etiqueta {@code !override} y un único valor. */
    private static void assertOnlyPort(Node service, String port) {
        Node ports = entries(service, "ports").get("ports");
        assertThat(ports.getTag().getValue()).isEqualTo("!override");
        assertThat(((SequenceNode) ports).getValue()).singleElement().isInstanceOfSatisfying(ScalarNode.class,
                value -> assertThat(value.getValue()).isEqualTo(port));
    }

    /** Valores de un mapa, cuyas claves tienen que ser exactamente {@code keys}. */
    private static Map<String, Node> entries(Node map, String... keys) {
        Map<String, Node> values = new LinkedHashMap<>();
        for (NodeTuple entry : ((MappingNode) map).getValue()) {
            values.put(((ScalarNode) entry.getKeyNode()).getValue(), entry.getValueNode());
        }
        assertThat(values).containsOnlyKeys(keys);
        return values;
    }
}
