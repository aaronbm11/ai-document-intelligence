package com.docintel.processing;

import com.docintel.processing.internal.NativeTextReader;
import com.docintel.processing.internal.OcrDpiCalculator;
import com.docintel.processing.internal.PageRenderer;
import com.docintel.processing.internal.PageTextReader;
import com.docintel.processing.internal.PdfBoxPageRenderer;
import com.docintel.processing.internal.UsefulTextDetector;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Obtiene el texto por página de un PDF de factura o albarán: valida el fichero (tamaño, firma, cifrado, legibilidad
 * y número de páginas, en ese orden), extrae el texto nativo con PDFBox y recurre al OCR solo en las páginas sin texto
 * útil. Sin dependencias de Spring. Cada aviso se registra en el log (WARN, en español) con su detalle técnico, que
 * no sale en {@link ProcessingWarning#args()}.
 */
public final class PdfTextExtractor {

    private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    /** Longitud máxima del detalle del OCR en el log. */
    static final int MAX_LOG_DETAIL_CHARS = 500;
    private static final OcrListener NO_OCR_LISTENER = (page, pageCount) -> {};
    private static final Logger LOG = LoggerFactory.getLogger(PdfTextExtractor.class);

    private final ProcessingProperties properties;
    private final OcrEngine ocrEngine;
    private final PageRenderer pageRenderer;
    private final UsefulTextDetector usefulTextDetector;
    private final OcrDpiCalculator dpiCalculator;
    private final PageTextReader pageTextReader;

    public PdfTextExtractor(ProcessingProperties properties, OcrEngine ocrEngine) {
        this(properties, ocrEngine, new PdfBoxPageRenderer());
    }

    /** Permite a los tests del paquete sustituir el renderizador de páginas. */
    PdfTextExtractor(ProcessingProperties properties, OcrEngine ocrEngine, PageRenderer pageRenderer) {
        this(properties, ocrEngine, pageRenderer, new NativeTextReader());
    }

    /** Permite a los tests del paquete sustituir el renderizador y el lector de texto nativo. */
    PdfTextExtractor(ProcessingProperties properties, OcrEngine ocrEngine, PageRenderer pageRenderer,
            PageTextReader pageTextReader) {
        if (properties == null) {
            throw new IllegalArgumentException("properties no puede ser nulo");
        }
        if (ocrEngine == null) {
            throw new IllegalArgumentException("ocrEngine no puede ser nulo");
        }
        if (pageRenderer == null) {
            throw new IllegalArgumentException("pageRenderer no puede ser nulo");
        }
        if (pageTextReader == null) {
            throw new IllegalArgumentException("pageTextReader no puede ser nulo");
        }
        this.pageTextReader = pageTextReader;
        this.properties = properties;
        this.ocrEngine = ocrEngine;
        this.pageRenderer = pageRenderer;
        this.usefulTextDetector = new UsefulTextDetector(properties.minNativeChars());
        this.dpiCalculator = new OcrDpiCalculator(
                properties.dpi(), properties.maxImagePixels(), ProcessingProperties.MIN_OCR_DPI);
    }

    /**
     * Procesa el contenido de un fichero.
     *
     * @param content contenido del fichero, no nulo
     * @param fileName nombre informativo (puede ser nulo); no influye en ninguna decisión
     * @throws IllegalArgumentException si {@code content} es nulo
     */
    public PdfProcessingOutcome process(byte[] content, String fileName) {
        return process(content, fileName, NO_OCR_LISTENER);
    }

    /**
     * Como {@link #process(byte[], String)}, con un aviso antes de renderizar cada página que va a pasar por el OCR. Las
     * páginas con texto útil y las demasiado grandes no generan aviso. Una excepción de {@code ocrListener} se propaga.
     *
     * @param ocrListener quien recibe los avisos, no nulo
     * @throws IllegalArgumentException si {@code content} u {@code ocrListener} son nulos
     */
    public PdfProcessingOutcome process(byte[] content, String fileName, OcrListener ocrListener) {
        long start = System.nanoTime();
        if (content == null) {
            throw new IllegalArgumentException("content no puede ser nulo");
        }
        if (ocrListener == null) {
            throw new IllegalArgumentException("ocrListener no puede ser nulo");
        }
        return processBytes(content, fileName, start, ocrListener);
    }

    /**
     * Procesa el contenido de un flujo, leyendo como máximo {@code maxFileSizeBytes + 1} bytes. El flujo no se cierra:
     * lo cierra quien lo abrió.
     *
     * @param content flujo con el contenido del fichero, no nulo
     * @param fileName nombre informativo (puede ser nulo); no influye en ninguna decisión
     * @throws IllegalArgumentException si {@code content} es nulo
     * @throws UncheckedIOException si falla la lectura del flujo
     */
    public PdfProcessingOutcome process(InputStream content, String fileName) {
        long start = System.nanoTime();
        if (content == null) {
            throw new IllegalArgumentException("content no puede ser nulo");
        }
        byte[] bytes;
        try {
            bytes = content.readNBytes(Math.toIntExact(properties.maxFileSizeBytes() + 1));
        } catch (IOException e) {
            throw new UncheckedIOException("error al leer el contenido del fichero", e);
        }
        return processBytes(bytes, fileName, start, NO_OCR_LISTENER);
    }

    private PdfProcessingOutcome processBytes(
            byte[] content, String fileName, long start, OcrListener ocrListener) {
        if (content.length > properties.maxFileSizeBytes()) {
            return reject(RejectionCode.TOO_LARGE,
                    "El fichero supera el tamaño máximo de " + properties.maxFileSizeBytes() + " bytes");
        }
        if (!startsWithPdfSignature(content)) {
            return reject(RejectionCode.NOT_A_PDF, "El fichero no es un PDF: no empieza por la firma %PDF-");
        }
        PDDocument document;
        try {
            document = Loader.loadPDF(content);
        } catch (InvalidPasswordException e) {
            return reject(RejectionCode.ENCRYPTED, "El PDF exige contraseña para abrirse");
        } catch (IOException | RuntimeException e) {
            return unreadable(e);
        }
        try (document) {
            int pageCount;
            try {
                pageCount = document.getNumberOfPages();
            } catch (RuntimeException e) {
                return unreadable(e);
            }
            if (pageCount == 0) {
                return reject(RejectionCode.NO_PAGES, "El PDF no tiene ninguna página");
            }
            if (pageCount > properties.maxPages()) {
                return reject(RejectionCode.TOO_MANY_PAGES, "El PDF tiene " + pageCount
                        + " páginas y el máximo es " + properties.maxPages());
            }
            List<String> nativeTexts = new ArrayList<>(pageCount);
            try {
                for (int number = 1; number <= pageCount; number++) {
                    nativeTexts.add(pageTextReader.read(document, number));
                }
            } catch (IOException | RuntimeException e) {
                return unreadable(e);
            }
            return new PdfProcessingOutcome.Processed(
                    buildDocument(document, nativeTexts, fileName, content.length, start, ocrListener));
        } catch (IOException e) {
            // Solo puede venir de cerrar el documento, que se cargó entero en memoria.
            throw new UncheckedIOException("error al cerrar el documento", e);
        }
    }

    private ProcessedDocument buildDocument(PDDocument document, List<String> nativeTexts, String fileName,
            long sizeBytes, long start, OcrListener ocrListener) {
        List<ProcessedPage> pages = new ArrayList<>(nativeTexts.size());
        List<ProcessingWarning> warnings = new ArrayList<>();
        List<Integer> ocrPages = new ArrayList<>();
        for (int number = 1; number <= nativeTexts.size(); number++) {
            String nativeText = nativeTexts.get(number - 1);
            if (usefulTextDetector.hasUsefulText(nativeText)) {
                pages.add(new ProcessedPage(number, nativeText, TextSource.NATIVE, null));
            } else {
                ocrPages.add(number);
                pages.add(recognize(document, number, nativeTexts.size(), warnings, ocrListener));
            }
        }
        if (pages.stream().allMatch(page -> page.source() == TextSource.EMPTY)) {
            addWarning(warnings, new ProcessingWarning(WarningCode.NO_TEXT_IN_DOCUMENT, null,
                    "Ninguna página del documento tiene texto", List.of()), null);
        }
        ProcessingMetadata metadata = new ProcessingMetadata(fileName, sizeBytes, pages.size(), ocrPages,
                Duration.ofNanos(Math.max(0, System.nanoTime() - start)));
        return new ProcessedDocument(pages, warnings, metadata);
    }

    /** OCR de una página sin texto útil; cualquier fallo deja la página {@code EMPTY} con un aviso. */
    private ProcessedPage recognize(PDDocument document, int number, int pageCount, List<ProcessingWarning> warnings,
            OcrListener ocrListener) {
        PDRectangle cropBox;
        try {
            cropBox = document.getPage(number - 1).getCropBox();
        } catch (RuntimeException e) {
            addWarning(warnings, new ProcessingWarning(WarningCode.OCR_FAILED, number,
                    "No se pudo leer el tamaño de la página " + number + ": " + describe(e), pageArgs(number)),
                    e.getClass().getSimpleName());
            return empty(number, null);
        }
        OptionalInt effectiveDpi = dpiCalculator.effectiveDpi(cropBox.getWidth(), cropBox.getHeight());
        if (effectiveDpi.isEmpty()) {
            addWarning(warnings, new ProcessingWarning(WarningCode.OCR_PAGE_TOO_LARGE, number, "La página " + number
                    + " es demasiado grande para renderizarla con " + properties.maxImagePixels()
                    + " píxeles como máximo a " + ProcessingProperties.MIN_OCR_DPI + " DPI o más",
                    List.of(Integer.toString(number), Long.toString(properties.maxImagePixels()),
                            Integer.toString(ProcessingProperties.MIN_OCR_DPI))), null);
            return empty(number, null);
        }
        int dpi = effectiveDpi.getAsInt();
        ocrListener.onOcrPage(number, pageCount);
        BufferedImage image;
        try {
            image = pageRenderer.render(document, number - 1, dpi);
        } catch (IOException | RuntimeException e) {
            addWarning(warnings, new ProcessingWarning(WarningCode.OCR_FAILED, number,
                    "No se pudo renderizar la página " + number + ": " + describe(e), pageArgs(number)),
                    e.getClass().getSimpleName());
            return empty(number, null);
        }
        OcrResult result;
        try {
            result = ocrEngine.recognize(new OcrRequest(number, image, dpi));
        } catch (RuntimeException e) {
            addWarning(warnings, new ProcessingWarning(WarningCode.OCR_FAILED, number,
                    "El OCR falló en la página " + number + ": " + describe(e), pageArgs(number)),
                    e.getClass().getSimpleName());
            return empty(number, dpi);
        }
        return switch (result.status()) {
            case SUCCESS -> {
                if (UsefulTextDetector.isBlank(result.text())) {
                    addWarning(warnings, new ProcessingWarning(WarningCode.OCR_NO_TEXT, number,
                            "El OCR no reconoció texto en la página " + number, pageArgs(number)), null);
                    yield empty(number, dpi);
                }
                yield new ProcessedPage(
                        number, NativeTextReader.normalizeLineEndings(result.text()), TextSource.OCR, dpi);
            }
            case UNAVAILABLE -> warn(warnings, WarningCode.OCR_UNAVAILABLE,
                    "OCR no disponible en la página " + number, result, number, dpi);
            case FAILED -> warn(warnings, WarningCode.OCR_FAILED,
                    "El OCR falló en la página " + number, result, number, dpi);
            case TIMEOUT -> warn(warnings, WarningCode.OCR_TIMEOUT,
                    "El OCR agotó el tiempo en la página " + number, result, number, dpi);
        };
    }

    private static ProcessedPage warn(List<ProcessingWarning> warnings, WarningCode code, String message,
            OcrResult result, int number, int dpi) {
        String detail = result.detail();
        boolean noDetail = detail == null || detail.isBlank();
        addWarning(warnings, new ProcessingWarning(
                code, number, noDetail ? message : message + ": " + detail, pageArgs(number)),
                noDetail ? null : logDetail(detail));
        return empty(number, dpi);
    }

    /** Argumentos de un aviso de página: solo la página, en decimal. */
    private static List<String> pageArgs(int number) {
        return List.of(Integer.toString(number));
    }

    /**
     * Añade el aviso y lo registra en una sola línea WARN en español con su código, su página (si la tiene) y el
     * detalle (si lo hay). El detalle es la salida del motor de OCR ya saneada o el nombre simple de la clase de una
     * excepción; nunca el texto de las páginas, el nombre del fichero, el mensaje de la excepción ni una traza.
     */
    private static void addWarning(List<ProcessingWarning> warnings, ProcessingWarning warning, String detail) {
        warnings.add(warning);
        StringBuilder line = new StringBuilder("Aviso del procesado: código=").append(warning.code());
        if (warning.page() != null) {
            line.append(", página=").append(warning.page());
        }
        if (detail != null) {
            line.append(", detalle=").append(detail);
        }
        LOG.warn(line.toString());
    }

    /**
     * Detalle del OCR para el log: cada secuencia de saltos de línea cambiada por un espacio (el aviso ocupa una sola
     * línea) y recortado a {@value #MAX_LOG_DETAIL_CHARS} caracteres.
     */
    static String logDetail(String detail) {
        String singleLine = detail.replaceAll("[\\r\\n]+", " ");
        return singleLine.length() <= MAX_LOG_DETAIL_CHARS ? singleLine
                : singleLine.substring(0, MAX_LOG_DETAIL_CHARS);
    }

    private static ProcessedPage empty(int number, Integer ocrDpi) {
        return new ProcessedPage(number, "", TextSource.EMPTY, ocrDpi);
    }

    private static String describe(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + " " + e.getMessage();
    }

    private static boolean startsWithPdfSignature(byte[] content) {
        return content.length >= PDF_SIGNATURE.length
                && Arrays.equals(content, 0, PDF_SIGNATURE.length, PDF_SIGNATURE, 0, PDF_SIGNATURE.length);
    }

    private static PdfProcessingOutcome unreadable(Exception cause) {
        return reject(RejectionCode.UNREADABLE, "El PDF no se puede leer: " + cause.getClass().getSimpleName());
    }

    private static PdfProcessingOutcome reject(RejectionCode code, String message) {
        return new PdfProcessingOutcome.Rejected(code, message);
    }
}
