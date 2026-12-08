package com.docintel.document;

import java.util.List;

/**
 * Página de la lista de documentos.
 *
 * @param items documentos de la página, en orden
 * @param page número de página, desde 0
 * @param size tamaño de página pedido
 * @param totalItems documentos que cumplen el filtro, en todas las páginas
 */
public record DocumentPage(List<DocumentSummary> items, int page, int size, long totalItems) {

    public DocumentPage {
        items = List.copyOf(items);
    }
}
