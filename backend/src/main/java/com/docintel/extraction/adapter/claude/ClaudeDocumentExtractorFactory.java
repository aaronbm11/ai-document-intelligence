package com.docintel.extraction.adapter.claude;

import com.docintel.extraction.DocumentExtractorFactory;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractorSettings;
import com.docintel.extraction.TokenPrice;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link DocumentExtractorFactory} de Claude: cada extractor es un {@link ClaudeDocumentExtractor} con una copia de las
 * propiedades en la que solo cambia el modelo (misma clave, URL base, {@code max-tokens}, {@code effort}, tiempo
 * máximo, reintentos, versiones de prompt y precios). Guarda un extractor por modelo y los cierra todos al cerrarse.
 */
public final class ClaudeDocumentExtractorFactory implements DocumentExtractorFactory {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final ClaudeProperties properties;
    private final LongSupplier nanoTime;
    private final ClaudeDocumentExtractor.ClientFactory clientFactory;
    private final ExtractorSettings settings;
    private final Map<String, ClaudeDocumentExtractor> extractors = new LinkedHashMap<>();
    private boolean closed;

    /**
     * @throws IllegalArgumentException si no existe alguno de los prompts configurados
     */
    public ClaudeDocumentExtractorFactory(ClaudeProperties properties) {
        this(properties, System::nanoTime, ClaudeDocumentExtractor::createClient);
    }

    /** Permite a los tests del paquete sustituir el reloj y el cliente del SDK. */
    ClaudeDocumentExtractorFactory(ClaudeProperties properties, LongSupplier nanoTime,
            ClaudeDocumentExtractor.ClientFactory clientFactory) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        this.clientFactory = Objects.requireNonNull(clientFactory, "clientFactory");
        this.settings = new ExtractorSettings(
                ClaudeDocumentExtractor.PROVIDER,
                properties.hasApiKey(),
                properties.effort().wireValue(),
                properties.maxTokens(),
                properties.maxRetries(),
                properties.timeout(),
                properties.invoicePromptVersion(),
                properties.deliveryNotePromptVersion(),
                promptsSha256(properties));
    }

    @Override
    public synchronized ClaudeDocumentExtractor forModel(String model) {
        ClaudeProperties.checkModel(model);
        return extractors.computeIfAbsent(model, name -> new ClaudeDocumentExtractor(withModel(name), nanoTime,
                clientFactory));
    }

    @Override
    public ExtractorSettings settings() {
        return settings;
    }

    @Override
    public Optional<TokenPrice> price(String model) {
        ClaudeProperties.ModelPrice price = model == null ? null : properties.pricing().get(model);
        return Optional.ofNullable(price).map(value -> new TokenPrice(value.inputPerMtok(), value.outputPerMtok()));
    }

    @Override
    public synchronized void close() {
        extractors.values().forEach(ClaudeDocumentExtractor::close);
        extractors.clear();
        closed = true;
    }

    /** Si ya se ha cerrado (para los tests del paquete). */
    synchronized boolean closed() {
        return closed;
    }

    private ClaudeProperties withModel(String model) {
        return new ClaudeProperties(properties.apiKey(), properties.baseUrl(), model, properties.maxTokens(),
                properties.effort(), properties.timeout(), properties.maxRetries(), properties.invoicePromptVersion(),
                properties.deliveryNotePromptVersion(), properties.pricing());
    }

    /**
     * SHA-256 de los UTF-8 del prompt de factura, el de albarán y los esquemas derivados de {@code INVOICE} y
     * {@code DELIVERY_NOTE}, en ese orden y unidos con {@code \n}.
     */
    static String promptsSha256(ClaudeProperties properties) {
        String joined = String.join("\n",
                PromptCatalog.load(DocumentType.INVOICE, properties.invoicePromptVersion()).text(),
                PromptCatalog.load(DocumentType.DELIVERY_NOTE, properties.deliveryNotePromptVersion()).text(),
                MAPPER.writeValueAsString(ClaudeOutputSchema.derive(DocumentType.INVOICE)),
                MAPPER.writeValueAsString(ClaudeOutputSchema.derive(DocumentType.DELIVERY_NOTE)));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(joined.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
