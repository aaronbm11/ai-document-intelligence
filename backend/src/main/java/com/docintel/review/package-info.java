/**
 * Módulo review: revisión humana de los documentos guardados (estados, corrección de campos, aprobación, rechazo,
 * control de versiones e historial), sin dependencias de Spring, {@code jakarta}, Jackson ni del SDK del LLM. Solo
 * conoce {@code extraction} y {@code validation}; solo {@code document} depende de él.
 *
 * <ul>
 *   <li>{@code ReviewService}: {@code find}, {@code correct}, {@code approve} y {@code reject}. Devuelve un
 *       {@code ReviewResult}.
 *   <li>{@code ReviewRepository}: puerto de persistencia, que implementa {@code document.persistence}. Guarda el
 *       original y la lista de acciones; los datos actuales no se guardan, se calculan aplicando las correcciones.
 *   <li>{@code review.internal}: aplicación de cambios a una extracción y reglas de los textos.
 * </ul>
 *
 * <p>Nadie comprueba el nombre de quien revisa: es un texto libre, no una identidad.
 */
package com.docintel.review;
