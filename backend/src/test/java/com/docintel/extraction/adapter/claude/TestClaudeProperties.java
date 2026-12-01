package com.docintel.extraction.adapter.claude;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Constructor de {@link ClaudeProperties} para tests: parte de los valores por defecto y cambia solo lo indicado.
 * «El extractor de prueba» de la spec usa {@link #forFakeApi(String)}: clave {@code sk-ant-test-0000} y
 * {@code base-url} del servidor HTTP falso local.
 */
final class TestClaudeProperties {

    static final String TEST_API_KEY = "sk-ant-test-0000";

    private String apiKey;
    private String baseUrl = ClaudeProperties.DEFAULT_BASE_URL;
    private String model = ClaudeProperties.DEFAULT_MODEL;
    private int maxTokens = ClaudeProperties.DEFAULT_MAX_TOKENS;
    private ClaudeProperties.Effort effort = ClaudeProperties.Effort.LOW;
    private Duration timeout = ClaudeProperties.DEFAULT_TIMEOUT;
    private int maxRetries = ClaudeProperties.DEFAULT_MAX_RETRIES;
    private String invoicePromptVersion = "v1";
    private String deliveryNotePromptVersion = "v1";
    private Map<String, ClaudeProperties.ModelPrice> pricing = new LinkedHashMap<>(ClaudeProperties.defaultPricing());

    static TestClaudeProperties defaults() {
        return new TestClaudeProperties();
    }

    static TestClaudeProperties forFakeApi(String baseUrl) {
        return new TestClaudeProperties().apiKey(TEST_API_KEY).baseUrl(baseUrl);
    }

    TestClaudeProperties apiKey(String value) {
        apiKey = value;
        return this;
    }

    TestClaudeProperties baseUrl(String value) {
        baseUrl = value;
        return this;
    }

    TestClaudeProperties model(String value) {
        model = value;
        return this;
    }

    TestClaudeProperties maxTokens(int value) {
        maxTokens = value;
        return this;
    }

    TestClaudeProperties effort(ClaudeProperties.Effort value) {
        effort = value;
        return this;
    }

    TestClaudeProperties timeout(Duration value) {
        timeout = value;
        return this;
    }

    TestClaudeProperties maxRetries(int value) {
        maxRetries = value;
        return this;
    }

    TestClaudeProperties invoicePromptVersion(String value) {
        invoicePromptVersion = value;
        return this;
    }

    TestClaudeProperties deliveryNotePromptVersion(String value) {
        deliveryNotePromptVersion = value;
        return this;
    }

    TestClaudeProperties price(String modelName, ClaudeProperties.ModelPrice price) {
        pricing.put(modelName, price);
        return this;
    }

    ClaudeProperties build() {
        return new ClaudeProperties(apiKey, baseUrl, model, maxTokens, effort, timeout, maxRetries,
                invoicePromptVersion, deliveryNotePromptVersion, pricing);
    }
}
