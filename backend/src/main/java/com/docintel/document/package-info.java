/**
 * Módulo document: carga y gestión de los documentos PDF recibidos. Es la capa superior del monolito: usa la API
 * pública de {@code processing}, {@code extraction} y {@code validation}, y ningún otro módulo depende de él.
 *
 * <ul>
 *   <li>Raíz del paquete: {@code DocumentPipeline}, que lleva un PDF por el flujo completo (procesado, clasificación con
 *       un extracto, enrutado, extracción y validación), y su resultado {@code PipelineResult}. Sin dependencias de
 *       Spring, Jackson ni del SDK del LLM.
 *   <li>{@code document.api}: API REST síncrona ({@code POST /api/documents}), DTOs de respuesta, mapeo explícito y
 *       errores como Problem Details. Único paquete que usa Spring Web y {@code jakarta.servlet}.
 *   <li>{@code document.config}: beans de Spring del pipeline y configuración {@code docintel.document.*}.
 * </ul>
 */
package com.docintel.document;
