/**
 * Módulo processing: obtención del texto por página de los PDF de facturas y albaranes.
 *
 * <p>API pública: {@link com.docintel.processing.PdfTextExtractor} valida el fichero (tamaño, firma {@code %PDF-},
 * cifrado, legibilidad y número de páginas) y devuelve un {@link com.docintel.processing.PdfProcessingOutcome}
 * ({@code Processed} o {@code Rejected} con un {@link com.docintel.processing.RejectionCode}). El texto nativo se
 * extrae con PDFBox; las páginas sin texto útil se renderizan y se envían al puerto
 * {@link com.docintel.processing.OcrEngine}, con un aviso previo por página a
 * {@link com.docintel.processing.OcrListener}. El mapa {@code ProcessedDocument.pageTexts()} es la entrada de
 * {@code DocumentExtractor}.
 *
 * <p>Subpaquetes: {@code internal} (lector PDFBox, detector de texto útil, cálculo del DPI y renderizado; no se usa
 * desde otros módulos), {@code ocr} (adaptador {@code TesseractCliOcrEngine}, que invoca el binario sin shell) y
 * {@code config} (configuración de Spring de {@code docintel.processing.*}).
 *
 * <p>Este módulo no depende de {@code extraction}, {@code validation} ni de ningún SDK de LLM, y es el único que usa
 * PDFBox.
 */
package com.docintel.processing;
