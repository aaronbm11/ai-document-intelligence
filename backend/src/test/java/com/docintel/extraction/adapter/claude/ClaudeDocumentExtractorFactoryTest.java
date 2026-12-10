package com.docintel.extraction.adapter.claude;

import static com.docintel.extraction.DocumentType.INVOICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.anthropic.client.AnthropicClient;
import com.docintel.extraction.DocumentExtractor;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionFailureReason;
import com.docintel.extraction.ExtractorSettings;
import com.docintel.extraction.TokenPrice;
import com.docintel.extraction.adapter.claude.FakeAnthropicApi.RecordedRequest;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Fábrica de extractores de Claude por modelo, contra el servidor HTTP falso. */
class ClaudeDocumentExtractorFactoryTest extends FakeApiTestSupport {

    private final List<ClaudeDocumentExtractorFactory> factories = new ArrayList<>();

    @AfterEach
    void closeFactories() {
        factories.forEach(ClaudeDocumentExtractorFactory::close);
    }

    private ClaudeDocumentExtractorFactory factory(TestClaudeProperties properties) {
        ClaudeDocumentExtractorFactory factory = new ClaudeDocumentExtractorFactory(properties.build());
        factories.add(factory);
        return factory;
    }

    private static String resource(String path) throws IOException {
        try (InputStream in = ClaudeDocumentExtractorFactoryTest.class.getClassLoader().getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String system(RecordedRequest request) {
        var system = request.json().get("system");
        return system.isString() ? system.stringValue() : system.get(0).get("text").stringValue();
    }

    // Spec: claude-extraction / Requirement: Fábrica de extractores de Claude por modelo / Scenario: El mismo effort explícito para los tres modelos
    @Test
    void elMismoEffortExplicitoParaLosTresModelos() throws IOException {
        ClaudeDocumentExtractorFactory factory = factory(testProperties());
        List<String> models = List.of("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5");
        for (String model : models) {
            api.enqueue(ClaudeResponses.invoice().model(model).response());
            factory.forModel(model).extract(INVOICE, invoicePages());
        }

        List<RecordedRequest> requests = api.requests();
        assertThat(requests).hasSize(3);
        assertThat(requests).extracting(request -> request.json().get("model").stringValue())
                .containsExactlyElementsOf(models);
        String prompt = resource("prompts/invoice/v1.md");
        for (RecordedRequest request : requests) {
            assertThat(request.json().get("output_config").get("effort").stringValue()).isEqualTo("low");
            assertThat(request.json().get("max_tokens").asInt()).isEqualTo(16000);
            assertThat(system(request)).isEqualTo(prompt);
        }
    }

    // Spec: claude-extraction / Requirement: Fábrica de extractores de Claude por modelo / Scenario: Effort configurado distinto
    @Test
    void effortConfiguradoDistinto() {
        ClaudeDocumentExtractorFactory factory = factory(testProperties().effort(ClaudeProperties.Effort.MEDIUM));
        api.enqueue(ClaudeResponses.invoice().model("claude-haiku-5-5").response());

        factory.forModel("claude-haiku-5-5").extract(INVOICE, invoicePages());

        assertThat(api.onlyRequest().json().get("output_config").get("effort").stringValue()).isEqualTo("medium");
        assertThat(factory.settings().effort()).isEqualTo("medium");
    }

    // Spec: claude-extraction / Requirement: Fábrica de extractores de Claude por modelo / Scenario: Modelo con formato no válido
    @Test
    void modeloConFormatoNoValido() {
        ClaudeDocumentExtractorFactory factory = factory(testProperties());

        assertThatThrownBy(() -> factory.forModel("Claude Opus")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> factory.forModel(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(api.requestCount()).isZero();
    }

    // Spec: claude-extraction / Requirement: Fábrica de extractores de Claude por modelo / Scenario: Fábrica sin clave
    @Test
    void fabricaSinClave() {
        ClaudeDocumentExtractorFactory factory = factory(testProperties().apiKey(null));

        assertThat(factory.settings().configured()).isFalse();
        DocumentExtractor extractor = factory.forModel("claude-sonnet-5-5");
        assertThat(failure(() -> extractor.extract(INVOICE, invoicePages())).reason())
                .isEqualTo(ExtractionFailureReason.NOT_CONFIGURED);
        assertThat(api.requestCount()).isZero();
    }

    // Spec: claude-extraction / Requirement: Instancias y cierre de la fábrica de Claude / Scenario: Misma instancia por modelo y cierre
    @Test
    void mismaInstanciaPorModeloYCierre() {
        AtomicInteger created = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        ClaudeDocumentExtractor.ClientFactory clients = properties -> {
            created.incrementAndGet();
            AnthropicClient real = ClaudeDocumentExtractor.createClient(properties);
            return (AnthropicClient) Proxy.newProxyInstance(AnthropicClient.class.getClassLoader(),
                    new Class<?>[] {AnthropicClient.class}, (proxy, method, args) -> {
                        if (method.getName().equals("close") && method.getParameterCount() == 0) {
                            closed.incrementAndGet();
                        }
                        try {
                            return method.invoke(real, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        };
        ClaudeDocumentExtractorFactory factory =
                new ClaudeDocumentExtractorFactory(testProperties().build(), System::nanoTime, clients);

        ClaudeDocumentExtractor first = factory.forModel("claude-sonnet-5-5");
        ClaudeDocumentExtractor second = factory.forModel("claude-sonnet-5-5");
        ClaudeDocumentExtractor third = factory.forModel("claude-haiku-5-5");
        factory.close();

        assertThat(second).isSameAs(first);
        assertThat(third).isNotSameAs(first);
        assertThat(created).hasValue(2);
        assertThat(closed).hasValue(2);
        assertThat(factory.closed()).isTrue();
    }

    // Spec: claude-extraction / Requirement: Ajustes y precios de la fábrica de Claude / Scenario: Ajustes y precios
    @Test
    void ajustesYPrecios() throws Exception {
        TestClaudeProperties properties = testProperties();
        ClaudeProperties built = properties.build();
        ClaudeDocumentExtractorFactory factory = factory(properties);

        ExtractorSettings settings = factory.settings();
        assertThat(settings.provider()).isEqualTo("anthropic");
        assertThat(settings.configured()).isTrue();
        assertThat(settings.effort()).isEqualTo("low");
        assertThat(settings.maxTokens()).isEqualTo(16_000);
        assertThat(settings.maxRetries()).isEqualTo(built.maxRetries());
        assertThat(settings.timeout()).isEqualTo(built.timeout());
        assertThat(settings.invoicePromptVersion()).isEqualTo("v1");
        assertThat(settings.deliveryNotePromptVersion()).isEqualTo("v1");

        JsonMapper mapper = JsonMapper.builder().build();
        String joined = String.join("\n", resource("prompts/invoice/v1.md"), resource("prompts/delivery-note/v1.md"),
                mapper.writeValueAsString(ClaudeOutputSchema.derive(DocumentType.INVOICE)),
                mapper.writeValueAsString(ClaudeOutputSchema.derive(DocumentType.DELIVERY_NOTE)));
        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(joined.getBytes(StandardCharsets.UTF_8)));
        assertThat(settings.promptsSha256()).isEqualTo(expected);

        TokenPrice haiku = factory.price("claude-haiku-5-5").orElseThrow();
        assertThat(haiku.inputPerMtok()).isEqualByComparingTo("0.10");
        assertThat(haiku.outputPerMtok()).isEqualByComparingTo("0.50");
        assertThat(factory.price("claude-nuevo-6")).isEmpty();
    }
}
