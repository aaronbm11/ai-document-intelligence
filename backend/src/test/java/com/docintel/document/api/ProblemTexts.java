package com.docintel.document.api;

import java.util.LinkedHashMap;
import java.util.Map;

/** Tabla de textos de los Problem Details de la decisión 9 del diseño: {@code slug → (title, detail)}. */
final class ProblemTexts {

    record Texts(String title, String detail) {}

    static final Map<String, Texts> BY_SLUG = new LinkedHashMap<>();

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
    }

    private ProblemTexts() {}

    private static void put(String slug, String title, String detail) {
        BY_SLUG.put(slug, new Texts(title, detail));
    }

    static Texts of(String slug) {
        Texts texts = BY_SLUG.get(slug);
        if (texts == null) {
            throw new IllegalArgumentException("slug sin textos: " + slug);
        }
        return texts;
    }
}
