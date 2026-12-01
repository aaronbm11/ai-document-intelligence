package com.docintel.extraction.adapter.claude.config;

import com.docintel.extraction.adapter.claude.ClaudeProperties;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Enlace de las propiedades {@code docintel.extraction.claude.*}. La validación vive en {@link ClaudeProperties}, a la
 * que se convierte con {@link #toProperties()}. {@link #toString()} nunca muestra la clave.
 *
 * @param apiKey clave de la API; en {@code application.properties} viene de {@code ANTHROPIC_API_KEY}
 * @param effort {@code low}, {@code medium} o {@code high}
 * @param pricing precios por modelo; se fusionan campo a campo sobre los de por defecto
 */
@ConfigurationProperties("docintel.extraction.claude")
public record ClaudeConfigurationProperties(
        String apiKey,
        @DefaultValue(ClaudeProperties.DEFAULT_BASE_URL) String baseUrl,
        @DefaultValue(ClaudeProperties.DEFAULT_MODEL) String model,
        @DefaultValue("16000") int maxTokens,
        @DefaultValue("low") String effort,
        @DefaultValue("300s") Duration timeout,
        @DefaultValue("2") int maxRetries,
        @DefaultValue PromptVersion promptVersion,
        Map<String, Price> pricing) {

    /** Propiedades {@code docintel.extraction.claude.prompt-version.*}. */
    public record PromptVersion(
            @DefaultValue(ClaudeProperties.DEFAULT_PROMPT_VERSION) String invoice,
            @DefaultValue(ClaudeProperties.DEFAULT_PROMPT_VERSION) String deliveryNote) {}

    /** Precio de un modelo en USD por millón de tokens; los dos son anulables en el enlace. */
    public record Price(BigDecimal inputPerMtok, BigDecimal outputPerMtok) {}

    /**
     * Convierte a {@link ClaudeProperties}. Los precios se fusionan campo a campo: para cada modelo y precio, el
     * configurado si existe y si no el de por defecto, sin borrar modelos. Un modelo sin alguno de sus dos precios tras
     * fusionar hace fallar la construcción con {@link IllegalArgumentException}.
     */
    public ClaudeProperties toProperties() {
        Map<String, ClaudeProperties.ModelPrice> merged = new LinkedHashMap<>(ClaudeProperties.defaultPricing());
        if (pricing != null) {
            pricing.forEach((name, configured) -> {
                ClaudeProperties.ModelPrice fallback = merged.get(name);
                BigDecimal input = configured != null && configured.inputPerMtok() != null
                        ? configured.inputPerMtok() : fallback == null ? null : fallback.inputPerMtok();
                BigDecimal output = configured != null && configured.outputPerMtok() != null
                        ? configured.outputPerMtok() : fallback == null ? null : fallback.outputPerMtok();
                merged.put(name, new ClaudeProperties.ModelPrice(input, output));
            });
        }
        return new ClaudeProperties(
                apiKey,
                baseUrl,
                model,
                maxTokens,
                ClaudeProperties.Effort.of(effort),
                timeout,
                maxRetries,
                promptVersion.invoice(),
                promptVersion.deliveryNote(),
                merged);
    }

    @Override
    public String toString() {
        return "ClaudeConfigurationProperties[apiKey=" + (apiKey == null || apiKey.isBlank() ? "<ausente>" : "***")
                + ", baseUrl=" + baseUrl
                + ", model=" + model
                + ", maxTokens=" + maxTokens
                + ", effort=" + effort
                + ", timeout=" + timeout
                + ", maxRetries=" + maxRetries
                + ", promptVersion=" + promptVersion
                + ", pricing=" + pricing + "]";
    }
}
