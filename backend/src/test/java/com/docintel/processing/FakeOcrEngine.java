package com.docintel.processing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Motor de OCR falso para los tests: responde por número de página (texto, estado o excepción) y registra cada
 * petición recibida (página, tamaño de la imagen y DPI) sin guardar la imagen. Por defecto responde
 * {@code UNAVAILABLE}.
 */
public final class FakeOcrEngine implements OcrEngine {

    /** Petición registrada: página, ancho y alto de la imagen en píxeles y DPI. */
    public record ReceivedRequest(int pageNumber, int width, int height, int dpi) {}

    private final Map<Integer, Supplier<OcrResult>> responses = new HashMap<>();
    private Supplier<OcrResult> defaultResponse = () -> OcrResult.unavailable("OCR falso sin respuesta configurada");
    private final List<ReceivedRequest> requests = new ArrayList<>();

    /** Devuelve {@code SUCCESS} con el texto en la página indicada. */
    public FakeOcrEngine text(int page, String text) {
        return result(page, OcrResult.success(text));
    }

    /** Devuelve el resultado indicado en la página. */
    public FakeOcrEngine result(int page, OcrResult result) {
        responses.put(page, () -> result);
        return this;
    }

    /** Lanza la excepción indicada en la página. */
    public FakeOcrEngine failWith(int page, RuntimeException exception) {
        responses.put(page, () -> {
            throw exception;
        });
        return this;
    }

    /** Resultado de las páginas sin respuesta propia. */
    public FakeOcrEngine byDefault(OcrResult result) {
        defaultResponse = () -> result;
        return this;
    }

    public List<ReceivedRequest> requests() {
        return List.copyOf(requests);
    }

    public List<Integer> requestedPages() {
        return requests.stream().map(ReceivedRequest::pageNumber).toList();
    }

    @Override
    public OcrResult recognize(OcrRequest request) {
        requests.add(new ReceivedRequest(
                request.pageNumber(), request.image().getWidth(), request.image().getHeight(), request.dpi()));
        return responses.getOrDefault(request.pageNumber(), defaultResponse).get();
    }
}
