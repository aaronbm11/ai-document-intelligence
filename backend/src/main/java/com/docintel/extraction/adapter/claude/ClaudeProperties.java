package com.docintel.extraction.adapter.claude;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Configuración del adaptador de Claude, sin ninguna dependencia de Spring ni del SDK. Los valores se validan al
 * construir; un valor no válido produce {@link IllegalArgumentException}. {@link #toString()} nunca muestra la clave.
 *
 * @param apiKey clave de la API; nula o en blanco significa «no configurado»
 * @param baseUrl URI absoluta {@code http} o {@code https} sin credenciales
 * @param model identificador del modelo ({@value #MODEL_PATTERN_TEXT})
 * @param maxTokens máximo de tokens de salida, entre {@link #MIN_MAX_TOKENS} y {@link #MAX_MAX_TOKENS}
 * @param effort nivel de esfuerzo
 * @param timeout tiempo máximo de la llamada, mayor que 0 y como mucho {@link #MAX_TIMEOUT}
 * @param maxRetries reintentos del SDK, entre 0 y {@link #MAX_RETRIES_LIMIT}
 * @param invoicePromptVersion versión del prompt de factura ({@code v1}, {@code v2}...)
 * @param deliveryNotePromptVersion versión del prompt de albarán
 * @param pricing precios por modelo en USD por millón de tokens
 */
public record ClaudeProperties(
        String apiKey,
        String baseUrl,
        String model,
        int maxTokens,
        Effort effort,
        Duration timeout,
        int maxRetries,
        String invoicePromptVersion,
        String deliveryNotePromptVersion,
        Map<String, ModelPrice> pricing) {

    public static final String DEFAULT_BASE_URL = "https://api.anthropic.com";
    public static final String DEFAULT_MODEL = "claude-opus-5-5";
    public static final int DEFAULT_MAX_TOKENS = 16_000;
    public static final int MIN_MAX_TOKENS = 1_024;
    public static final int MAX_MAX_TOKENS = 32_000;
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(300);
    public static final Duration MAX_TIMEOUT = Duration.ofSeconds(600);
    public static final int DEFAULT_MAX_RETRIES = 2;
    public static final int MAX_RETRIES_LIMIT = 5;
    public static final String DEFAULT_PROMPT_VERSION = "v1";

    private static final String MODEL_PATTERN_TEXT = "^[a-z0-9][a-z0-9.-]{0,99}$";
    private static final Pattern MODEL_PATTERN = Pattern.compile(MODEL_PATTERN_TEXT);
    private static final Pattern API_KEY_PATTERN = Pattern.compile("[\\x21-\\x7E]+");
    private static final Pattern PROMPT_VERSION_PATTERN = Pattern.compile("^v[1-9][0-9]*$");

    /** Nivel de esfuerzo admitido ({@code output_config.effort}). */
    public enum Effort {
        LOW, MEDIUM, HIGH;

        /** Valor que se envía a la API: {@code low}, {@code medium} o {@code high}. */
        public String wireValue() {
            return name().toLowerCase(Locale.ROOT);
        }

        /**
         * Convierte exactamente {@code low}, {@code medium} o {@code high} (en minúsculas y sin espacios).
         *
         * @throws IllegalArgumentException con cualquier otro valor
         */
        public static Effort of(String value) {
            for (Effort effort : values()) {
                if (effort.wireValue().equals(value)) {
                    return effort;
                }
            }
            throw new IllegalArgumentException("effort debe ser low, medium o high: " + value);
        }
    }

    /**
     * Precio de un modelo en USD por millón de tokens; los dos son obligatorios y ≥ 0.
     *
     * @param inputPerMtok precio por millón de tokens de entrada
     * @param outputPerMtok precio por millón de tokens de salida
     */
    public record ModelPrice(BigDecimal inputPerMtok, BigDecimal outputPerMtok) {

        public ModelPrice {
            requirePrice(inputPerMtok, "inputPerMtok");
            requirePrice(outputPerMtok, "outputPerMtok");
        }

        private static void requirePrice(BigDecimal price, String name) {
            if (price == null) {
                throw new IllegalArgumentException(name + " es obligatorio");
            }
            if (price.signum() < 0) {
                throw new IllegalArgumentException(name + " no puede ser negativo: " + price);
            }
        }
    }

    public ClaudeProperties {
        checkApiKey(apiKey);
        checkBaseUrl(baseUrl);
        checkModel(model);
        checkMaxTokens(maxTokens);
        checkEffort(effort);
        if (timeout == null || timeout.isNegative() || timeout.isZero() || timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException("timeout debe ser mayor que 0 y como mucho 600 s: " + timeout);
        }
        if (maxRetries < 0 || maxRetries > MAX_RETRIES_LIMIT) {
            throw new IllegalArgumentException(
                    "maxRetries debe estar entre 0 y " + MAX_RETRIES_LIMIT + ": " + maxRetries);
        }
        checkPromptVersion(invoicePromptVersion, "invoicePromptVersion");
        checkPromptVersion(deliveryNotePromptVersion, "deliveryNotePromptVersion");
        if (pricing == null) {
            throw new IllegalArgumentException("pricing no puede ser nulo");
        }
        Map<String, ModelPrice> copy = new LinkedHashMap<>();
        pricing.forEach((name, price) -> {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("el nombre de modelo de pricing no puede estar en blanco");
            }
            if (price == null) {
                throw new IllegalArgumentException("falta el precio del modelo " + name);
            }
            copy.put(name, price);
        });
        pricing = Collections.unmodifiableMap(copy);
    }

    /** Precios por defecto: Opus 5.5 4/20, Sonnet 5.5 2/10 y Haiku 5.5 0.10/0.50 USD por millón de tokens. */
    public static Map<String, ModelPrice> defaultPricing() {
        Map<String, ModelPrice> prices = new LinkedHashMap<>();
        prices.put("claude-opus-5-5", new ModelPrice(new BigDecimal("4"), new BigDecimal("20")));
        prices.put("claude-sonnet-5-5", new ModelPrice(new BigDecimal("2"), new BigDecimal("10")));
        prices.put("claude-haiku-5-5", new ModelPrice(new BigDecimal("0.10"), new BigDecimal("0.50")));
        return Collections.unmodifiableMap(prices);
    }

    /** Valores por defecto, sin clave. */
    public static ClaudeProperties defaults() {
        return new ClaudeProperties(
                null,
                DEFAULT_BASE_URL,
                DEFAULT_MODEL,
                DEFAULT_MAX_TOKENS,
                Effort.LOW,
                DEFAULT_TIMEOUT,
                DEFAULT_MAX_RETRIES,
                DEFAULT_PROMPT_VERSION,
                DEFAULT_PROMPT_VERSION,
                defaultPricing());
    }

    /** {@code true} si hay una clave no nula ni en blanco. */
    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String toString() {
        return "ClaudeProperties[apiKey=" + (hasApiKey() ? "***" : "<ausente>")
                + ", baseUrl=" + baseUrl
                + ", model=" + model
                + ", maxTokens=" + maxTokens
                + ", effort=" + effort
                + ", timeout=" + timeout
                + ", maxRetries=" + maxRetries
                + ", invoicePromptVersion=" + invoicePromptVersion
                + ", deliveryNotePromptVersion=" + deliveryNotePromptVersion
                + ", pricing=" + pricing + "]";
    }

    /**
     * Una clave no en blanco solo puede tener caracteres ASCII visibles: un carácter de control (por ejemplo, el
     * {@code \r} de un {@code .env} con CRLF) haría fallar la cabecera HTTP con un mensaje que contiene la clave. El
     * mensaje de error nunca la incluye.
     */
    private static void checkApiKey(String apiKey) {
        if (apiKey != null && !apiKey.isBlank() && !API_KEY_PATTERN.matcher(apiKey).matches()) {
            throw new IllegalArgumentException(
                    "apiKey solo puede contener caracteres ASCII visibles (¿espacios o un fin de línea CRLF en"
                            + " ANTHROPIC_API_KEY?)");
        }
    }

    private static void checkBaseUrl(String baseUrl) {
        if (baseUrl == null) {
            throw new IllegalArgumentException("baseUrl no puede ser nulo");
        }
        URI uri;
        try {
            uri = new URI(baseUrl);
        } catch (URISyntaxException e) {
            // No se muestra la URI: podría llevar credenciales.
            throw new IllegalArgumentException("baseUrl no es una URI válida");
        }
        String scheme = uri.getScheme();
        if (!uri.isAbsolute() || scheme == null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null) {
            throw new IllegalArgumentException("baseUrl debe ser una URI absoluta http o https");
        }
        if (uri.getRawUserInfo() != null) {
            // No se muestra la URI: contiene credenciales.
            throw new IllegalArgumentException("baseUrl no puede llevar credenciales");
        }
    }

    /** Límites de {@code model}, compartidos con la configuración de la clasificación. */
    static void checkModel(String model) {
        if (model == null || !MODEL_PATTERN.matcher(model).matches()) {
            throw new IllegalArgumentException("model debe cumplir " + MODEL_PATTERN_TEXT + ": " + model);
        }
    }

    /** Límites de {@code maxTokens}, compartidos con la configuración de la clasificación. */
    static void checkMaxTokens(int maxTokens) {
        if (maxTokens < MIN_MAX_TOKENS || maxTokens > MAX_MAX_TOKENS) {
            throw new IllegalArgumentException(
                    "maxTokens debe estar entre " + MIN_MAX_TOKENS + " y " + MAX_MAX_TOKENS + ": " + maxTokens);
        }
    }

    /** {@code effort} obligatorio, compartido con la configuración de la clasificación. */
    static void checkEffort(Effort effort) {
        if (effort == null) {
            throw new IllegalArgumentException("effort debe ser low, medium o high: null");
        }
    }

    /** Formato de las versiones de prompt ({@code v1}, {@code v2}...), compartido con la clasificación. */
    static void checkPromptVersion(String version, String name) {
        if (version == null || !PROMPT_VERSION_PATTERN.matcher(version).matches()) {
            throw new IllegalArgumentException(name + " debe cumplir ^v[1-9][0-9]*$: " + version);
        }
    }
}
