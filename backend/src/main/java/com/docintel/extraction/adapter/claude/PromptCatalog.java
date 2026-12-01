package com.docintel.extraction.adapter.claude;

import com.docintel.extraction.DocumentType;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Carga los prompts versionados de {@code prompts/<tipo>/<versión>.md} (extracción) y
 * {@code prompts/classification/<versión>.md} (clasificación), en UTF-8. El contenido se envía como {@code system} tal
 * cual, sin plantillas.
 */
final class PromptCatalog {

    /**
     * Prompt cargado.
     *
     * @param version versión registrada en los metadatos: {@code <tipo>/<versión>} (por ejemplo {@code invoice/v1} o
     *     {@code classification/v1})
     * @param text contenido íntegro del fichero
     */
    record Prompt(String version, String text) {}

    /** Carpeta de los prompts de clasificación. */
    static final String CLASSIFICATION_FOLDER = "classification";

    private PromptCatalog() {}

    /** Carpeta de prompts del tipo: {@code invoice} o {@code delivery-note}. */
    static String folder(DocumentType type) {
        return switch (Objects.requireNonNull(type, "type")) {
            case INVOICE -> "invoice";
            case DELIVERY_NOTE -> "delivery-note";
            case UNSUPPORTED -> throw new IllegalArgumentException("UNSUPPORTED no tiene prompt");
        };
    }

    /**
     * Carga el prompt del tipo y la versión.
     *
     * @throws IllegalArgumentException si no existe el fichero (el mensaje cita su ruta)
     */
    static Prompt load(DocumentType type, String version) {
        return load(folder(type), version);
    }

    /**
     * Carga el prompt de clasificación de la versión.
     *
     * @throws IllegalArgumentException si no existe el fichero (el mensaje cita su ruta)
     */
    static Prompt loadClassification(String version) {
        return load(CLASSIFICATION_FOLDER, version);
    }

    private static Prompt load(String folder, String version) {
        String path = "prompts/" + folder + "/" + version + ".md";
        try (InputStream in = PromptCatalog.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("no existe el prompt " + path);
            }
            return new Prompt(folder + "/" + version, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo leer el prompt " + path, e);
        }
    }
}
