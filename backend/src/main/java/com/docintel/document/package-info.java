/**
 * Módulo document: carga y gestión de los documentos PDF recibidos. Es la capa superior del monolito: usa la API
 * pública de {@code processing}, {@code extraction} y {@code validation}, y ningún otro módulo depende de él.
 *
 * <ul>
 *   <li>Raíz del paquete (sin dependencias de Spring, {@code jakarta}, Jackson ni del SDK del LLM):
 *       <ul>
 *         <li>{@code DocumentPipeline}, que lleva un PDF por el flujo completo (procesado, clasificación con un
 *             extracto, enrutado, extracción y validación), y su resultado {@code PipelineResult};
 *         <li>{@code DocumentService}, el servicio de aplicación: SHA-256, duplicado sin reprocesar, pipeline y
 *             guardado, sin transacciones alrededor del LLM; devuelve un {@code SubmissionResult};
 *         <li>el puerto de persistencia {@code DocumentRepository}, con {@code NewDocument}, {@code StoredDocument} y
 *             {@code DuplicateDocumentException}.
 *       </ul>
 *   <li>{@code document.api}: API REST síncrona ({@code POST /api/documents} y {@code GET /api/documents/{id}}), DTOs
 *       de respuesta, mapeo explícito y errores como Problem Details. Único paquete que usa Spring Web y
 *       {@code jakarta.servlet}. No depende de {@code document.persistence}.
 *   <li>{@code document.persistence}: adaptador del puerto con JPA sobre PostgreSQL (entidades, Spring Data, el
 *       formato versionado del resultado en {@code jsonb} y la única transacción de escritura). Único paquete que usa
 *       JPA, Spring Data, las transacciones de Spring e Hibernate. No depende de {@code document.api}.
 *   <li>{@code document.config}: beans de Spring del pipeline y del servicio, y configuración
 *       {@code docintel.document.*}.
 * </ul>
 */
package com.docintel.document;
