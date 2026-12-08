/**
 * Módulo document: carga y gestión de los documentos PDF recibidos. Es la capa superior del monolito: usa la API
 * pública de {@code processing}, {@code extraction}, {@code validation} y {@code review}, y ningún otro módulo depende
 * de él.
 *
 * <ul>
 *   <li>Raíz del paquete (sin dependencias de Spring, {@code jakarta}, Jackson ni del SDK del LLM):
 *       <ul>
 *         <li>{@code DocumentPipeline}, que lleva un PDF por el flujo completo (procesado, clasificación con un
 *             extracto, enrutado, extracción y validación), y su resultado {@code PipelineResult};
 *         <li>{@code DocumentService}, el servicio de aplicación: SHA-256, duplicado sin reprocesar, pipeline y
 *             guardado, sin transacciones alrededor del LLM; devuelve un {@code SubmissionResult};
 *         <li>{@code ProgressListener}, que los dos admiten para avisar al empezar cada {@code ProcessingStep};
 *         <li>el puerto de persistencia {@code DocumentRepository}, con {@code NewDocument}, {@code StoredDocument} y
 *             {@code DuplicateDocumentException}; para la lista, {@code DocumentPage} y {@code DocumentSummary}, y para
 *             la descarga del PDF, {@code DocumentContent}.
 *       </ul>
 *   <li>{@code document.api}: API REST: subida, con respuesta JSON o con un flujo de eventos que avisa de cada paso
 *       ({@code ProgressStream}), consulta, lista y descarga del PDF ({@code DocumentController}) y acciones de
 *       revisión ({@code ReviewController}), con sus DTOs, mapeo explícito y errores como Problem Details. Único
 *       paquete que usa Spring Web y {@code jakarta.servlet}. No depende de {@code document.persistence}.
 *   <li>{@code document.persistence}: adaptadores con JPA sobre PostgreSQL de
 *       {@code DocumentRepository} y del puerto {@code ReviewRepository} de {@code review} (entidades, Spring Data, el
 *       formato versionado del resultado y los cambios de la revisión en {@code jsonb}, y las transacciones). Único
 *       paquete que usa JPA, Spring Data, las transacciones de Spring e Hibernate. No depende de {@code document.api}.
 *   <li>{@code document.config}: beans de Spring del pipeline, del servicio y de la revisión, y configuración
 *       {@code docintel.document.*}.
 * </ul>
 */
package com.docintel.document;
