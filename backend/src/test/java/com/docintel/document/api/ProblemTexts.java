package com.docintel.document.api;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tablas de textos de los Problem Details ({@code slug → (title, detail)}): la española ({@link #BY_SLUG}, idioma por
 * defecto) y la inglesa ({@link #EN}), con los 22 {@code type} de la decisión 8 del diseño de {@code add-api-i18n}
 * más {@code document-not-found} (decisión 7 del diseño de {@code add-persistence-docker}).
 */
final class ProblemTexts {

    record Texts(String title, String detail) {}

    /** Textos en español. */
    static final Map<String, Texts> BY_SLUG = new LinkedHashMap<>();
    /** Textos en inglés. */
    static final Map<String, Texts> EN = new LinkedHashMap<>();

    static {
        put("invalid-request", "Petición no válida",
                "La petición debe ser multipart/form-data con el fichero PDF en la parte 'file'.");
        put("unsupported-media-type", "Tipo de contenido no admitido",
                "La petición debe enviarse como multipart/form-data.");
        put("file-too-large", "Fichero demasiado grande", "El fichero supera el tamaño máximo permitido.");
        put("file-not-a-pdf", "El fichero no es un PDF",
                "El fichero no empieza por la firma %PDF- de un documento PDF.");
        put("file-encrypted", "PDF protegido con contraseña", "El PDF exige una contraseña para abrirse.");
        put("file-unreadable", "PDF ilegible", "El PDF está dañado o no se puede leer.");
        put("file-no-pages", "PDF sin páginas", "El PDF no tiene ninguna página.");
        put("file-too-many-pages", "Demasiadas páginas", "El PDF supera el número máximo de páginas permitido.");
        put("llm-not-configured", "Proveedor de LLM no configurado",
                "El servicio no está configurado: falta la clave del proveedor de LLM.");
        put("llm-authentication-failed", "Credenciales rechazadas por el proveedor de LLM",
                "El proveedor de LLM rechazó las credenciales configuradas.");
        put("llm-request-rejected", "Petición rechazada por el proveedor de LLM",
                "El proveedor de LLM rechazó la petición.");
        put("llm-rate-limited", "Límite de peticiones del proveedor de LLM",
                "El proveedor de LLM ha alcanzado su límite de peticiones. Inténtalo más tarde.");
        put("llm-provider-unavailable", "Proveedor de LLM no disponible",
                "El proveedor de LLM no está disponible. Inténtalo más tarde.");
        put("llm-timeout", "Tiempo agotado con el proveedor de LLM",
                "El proveedor de LLM no respondió a tiempo. Inténtalo más tarde.");
        put("llm-truncated", "Respuesta del LLM incompleta",
                "La respuesta del proveedor de LLM se cortó antes de terminar.");
        put("llm-refused", "El LLM rechazó el documento", "El modelo rechazó procesar el documento.");
        put("llm-empty-response", "Respuesta del LLM vacía", "El proveedor de LLM devolvió una respuesta vacía.");
        put("llm-invalid-response", "Respuesta del LLM no válida",
                "La respuesta del proveedor de LLM no tiene el formato esperado.");
        put("internal-error", "Error interno", "Error interno al procesar el documento");
        put("not-found", "Recurso no encontrado", "La ruta solicitada no existe.");
        put("method-not-allowed", "Método no permitido", "El método HTTP no está permitido en esta ruta.");
        put("not-acceptable", "Formato de respuesta no admitido",
                "La API solo puede responder con application/json.");
        put("document-not-found", "Documento no encontrado", "No existe ningún documento con ese identificador.");

        en("invalid-request", "Invalid request",
                "The request must be multipart/form-data with the PDF file in the 'file' part.");
        en("unsupported-media-type", "Unsupported content type", "The request must be sent as multipart/form-data.");
        en("file-too-large", "File too large", "The file exceeds the maximum allowed size.");
        en("file-not-a-pdf", "The file is not a PDF",
                "The file does not start with the %PDF- signature of a PDF document.");
        en("file-encrypted", "Password-protected PDF", "The PDF requires a password to be opened.");
        en("file-unreadable", "Unreadable PDF", "The PDF is damaged or cannot be read.");
        en("file-no-pages", "PDF without pages", "The PDF has no pages.");
        en("file-too-many-pages", "Too many pages", "The PDF exceeds the maximum number of pages allowed.");
        en("llm-not-configured", "LLM provider not configured",
                "The service is not configured: the LLM provider key is missing.");
        en("llm-authentication-failed", "Credentials rejected by the LLM provider",
                "The LLM provider rejected the configured credentials.");
        en("llm-request-rejected", "Request rejected by the LLM provider", "The LLM provider rejected the request.");
        en("llm-rate-limited", "LLM provider rate limit",
                "The LLM provider has reached its request limit. Try again later.");
        en("llm-provider-unavailable", "LLM provider unavailable",
                "The LLM provider is not available. Try again later.");
        en("llm-timeout", "LLM provider timeout", "The LLM provider did not respond in time. Try again later.");
        en("llm-truncated", "Incomplete LLM response", "The LLM provider response was cut off before it finished.");
        en("llm-refused", "The LLM refused the document", "The model refused to process the document.");
        en("llm-empty-response", "Empty LLM response", "The LLM provider returned an empty response.");
        en("llm-invalid-response", "Invalid LLM response",
                "The LLM provider response does not have the expected format.");
        en("internal-error", "Internal error", "Internal error while processing the document");
        en("not-found", "Resource not found", "The requested path does not exist.");
        en("method-not-allowed", "Method not allowed", "The HTTP method is not allowed on this path.");
        en("not-acceptable", "Response format not acceptable", "The API can only respond with application/json.");
        en("document-not-found", "Document not found", "There is no document with that identifier.");
    }

    private ProblemTexts() {}

    private static void put(String slug, String title, String detail) {
        BY_SLUG.put(slug, new Texts(title, detail));
    }

    private static void en(String slug, String title, String detail) {
        EN.put(slug, new Texts(title, detail));
    }

    /** Textos en inglés de un {@code type}. */
    static Texts en(String slug) {
        Texts texts = EN.get(slug);
        if (texts == null) {
            throw new IllegalArgumentException("slug sin textos en inglés: " + slug);
        }
        return texts;
    }

    static Texts of(String slug) {
        Texts texts = BY_SLUG.get(slug);
        if (texts == null) {
            throw new IllegalArgumentException("slug sin textos: " + slug);
        }
        return texts;
    }
}
