package com.docintel.document.api;

import com.docintel.document.ProcessingStep;
import com.docintel.document.ProgressListener;
import com.docintel.extraction.LlmModel;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

/**
 * Flujo de eventos (SSE) de una subida, escrito en el hilo de la petición. Cada evento es una línea {@code event:}, una
 * línea {@code data:} con JSON y una línea en blanco, y se envía en cuanto se escribe.
 *
 * <p>Si el cliente se ha ido, lo registra una vez, deja de escribir y no lanza nada: el procesado tiene que terminar y
 * guardar el documento, porque la llamada al LLM ya está pagada.
 */
final class ProgressStream implements ProgressListener {

    private static final Logger LOG = LoggerFactory.getLogger(ProgressStream.class);

    private final HttpServletResponse response;
    private final JsonMapper mapper;
    private boolean disconnected;

    private ProgressStream(HttpServletResponse response, JsonMapper mapper) {
        this.response = response;
        this.mapper = mapper;
    }

    /** Fija el estado y las cabeceras del flujo, que salen con el primer evento. */
    static ProgressStream open(HttpServletResponse response, JsonMapper mapper) {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return new ProgressStream(response, mapper);
    }

    /** Evento con su JSON ya generado: si generarlo falla, no se ha escrito nada. */
    record Event(String name, String json) {

        Event {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(json, "json");
        }
    }

    @Override
    public void onStep(ProcessingStep step) {
        send(new Event("step", mapper.writeValueAsString(data(step))));
    }

    /** Evento final de un documento guardado; {@code location} es nulo si ya lo estaba. */
    Event document(String location, DocumentResponse document) {
        return new Event("document",
                mapper.writeValueAsString(new DocumentData(location != null, location, document)));
    }

    /** Evento final de un fallo. */
    Event error(ProblemDetail problem) {
        return new Event("error", mapper.writeValueAsString(problem));
    }

    /** Escribe el evento y lo envía sin esperar a los siguientes. */
    void send(Event event) {
        if (disconnected) {
            return;
        }
        String text = "event: " + event.name() + "\ndata: " + event.json() + "\n\n";
        try {
            response.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
            response.flushBuffer();
        } catch (IOException e) {
            disconnected = true;
            LOG.info("El cliente cerró el flujo de eventos; el procesado continúa");
        }
    }

    private static Object data(ProcessingStep step) {
        return switch (step) {
            case ProcessingStep.PdfReading reading -> new StepData("PDF_READING");
            case ProcessingStep.Ocr ocr -> new OcrData("OCR", ocr.page(), ocr.pageCount());
            case ProcessingStep.Classification classification -> new ClassificationData("CLASSIFICATION",
                    provider(classification.model()), model(classification.model()));
            case ProcessingStep.Extraction extraction -> new ExtractionData("EXTRACTION",
                    extraction.documentType().name(), provider(extraction.model()), model(extraction.model()));
            case ProcessingStep.Validation validation -> new StepData("VALIDATION");
        };
    }

    private static String provider(Optional<LlmModel> model) {
        return model.map(LlmModel::provider).orElse(null);
    }

    private static String model(Optional<LlmModel> model) {
        return model.map(LlmModel::model).orElse(null);
    }

    record StepData(String step) {}

    record OcrData(String step, int page, int pageCount) {}

    record ClassificationData(String step, String provider, String model) {}

    record ExtractionData(String step, String documentType, String provider, String model) {}

    record DocumentData(boolean created, String location, DocumentResponse document) {}
}
