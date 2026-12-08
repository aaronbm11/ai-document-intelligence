package com.docintel.document.api;

import com.docintel.document.DocumentPage;
import com.docintel.document.DocumentSummary;
import java.util.List;

/**
 * Cuerpo JSON de {@code GET /api/documents}: una página de documentos, sin sus datos extraídos.
 *
 * @param items documentos de la página, los más recientes primero
 * @param page número de página, desde 0
 * @param size tamaño de página pedido
 * @param totalItems documentos que cumplen el filtro, en todas las páginas
 */
public record DocumentListResponse(List<Item> items, int page, int size, long totalItems) {

    /** Documento de la lista, con los mismos nombres que en {@link DocumentResponse}. */
    public record Item(
            String id,
            String fileName,
            String createdAt,
            int pageCount,
            String status,
            String outcome,
            String documentType,
            String reviewStatus,
            Llm llm) {}

    /** Llamadas al LLM que procesaron el documento, en el mismo sitio que en el detalle; vacía si no hubo ninguna. */
    public record Llm(List<LlmCall> calls) {}

    /** Etapa, proveedor y modelo exacto de una llamada. Los tokens, la latencia y el coste están solo en el detalle. */
    public record LlmCall(String stage, String provider, String model) {}

    static DocumentListResponse of(DocumentPage page) {
        return new DocumentListResponse(page.items().stream().map(DocumentListResponse::item).toList(), page.page(),
                page.size(), page.totalItems());
    }

    private static Item item(DocumentSummary document) {
        return new Item(
                document.id().toString(),
                document.fileName(),
                document.createdAt().toString(),
                document.pageCount(),
                document.status().name(),
                document.outcome().name(),
                document.documentType() == null ? null : document.documentType().name(),
                document.reviewStatus().name(),
                new Llm(document.calls().stream()
                        .map(call -> new LlmCall(call.stage().name(), call.provider(), call.model()))
                        .toList()));
    }
}
