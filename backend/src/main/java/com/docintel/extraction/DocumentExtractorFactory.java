package com.docintel.extraction;

import java.util.Optional;

/**
 * Fábrica de extractores por modelo. Cada extractor tiene la misma configuración que el extractor por defecto salvo el
 * modelo (mismo {@code effort}, mismos {@code max_tokens}, mismo tiempo máximo, mismos reintentos y mismas versiones de
 * prompt). La implementan los adaptadores de proveedores de LLM; quien la usa no conoce el proveedor ni su SDK.
 */
public interface DocumentExtractorFactory extends AutoCloseable {

    /**
     * Extractor del modelo indicado; para un mismo modelo, siempre la misma instancia.
     *
     * @throws IllegalArgumentException si el modelo no tiene un formato válido para el proveedor
     */
    DocumentExtractor forModel(String model);

    /** Ajustes comunes a todos los extractores de la fábrica. */
    ExtractorSettings settings();

    /** Precio del modelo (también vale para el de clasificación), o vacío si no está configurado. */
    Optional<TokenPrice> price(String model);

    /** Cierra todos los extractores creados. */
    @Override
    void close();
}
