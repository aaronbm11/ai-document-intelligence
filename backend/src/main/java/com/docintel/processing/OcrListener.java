package com.docintel.processing;

/** Recibe un aviso antes de renderizar cada página que va a pasar por el OCR. */
@FunctionalInterface
public interface OcrListener {

    /**
     * @param page número de la página en el documento (≥ 1)
     * @param pageCount total de páginas del documento
     */
    void onOcrPage(int page, int pageCount);
}
