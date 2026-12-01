package com.docintel.extraction.adapter.claude;

/**
 * Configuración propia de la clasificación con Claude, sin ninguna dependencia de Spring ni del SDK. La clave, la URL
 * base, el tiempo máximo, los reintentos y los precios son los de {@link ClaudeProperties}. Los valores se validan al
 * construir con los mismos límites que la extracción; un valor no válido produce {@link IllegalArgumentException}.
 *
 * @param model identificador del modelo de clasificación
 * @param maxTokens máximo de tokens de salida, entre {@link ClaudeProperties#MIN_MAX_TOKENS} y
 *     {@link ClaudeProperties#MAX_MAX_TOKENS}
 * @param effort nivel de esfuerzo
 * @param promptVersion versión del prompt de clasificación ({@code v1}, {@code v2}...)
 */
public record ClaudeClassificationProperties(
        String model, int maxTokens, ClaudeProperties.Effort effort, String promptVersion) {

    public static final String DEFAULT_MODEL = "claude-haiku-5-5";
    public static final int DEFAULT_MAX_TOKENS = 2_048;

    public ClaudeClassificationProperties {
        ClaudeProperties.checkModel(model);
        ClaudeProperties.checkMaxTokens(maxTokens);
        ClaudeProperties.checkEffort(effort);
        ClaudeProperties.checkPromptVersion(promptVersion, "promptVersion");
    }

    /** Valores por defecto: Haiku 5.5, 2 048 tokens, effort {@code low} y prompt {@code v1}. */
    public static ClaudeClassificationProperties defaults() {
        return new ClaudeClassificationProperties(DEFAULT_MODEL, DEFAULT_MAX_TOKENS, ClaudeProperties.Effort.LOW,
                ClaudeProperties.DEFAULT_PROMPT_VERSION);
    }
}
