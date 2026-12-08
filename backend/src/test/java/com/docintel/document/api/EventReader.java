package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Lector de test del flujo de eventos. Es estricto: cada evento tiene que ser una línea {@code event:}, una única línea
 * {@code data:} con JSON y una línea en blanco, sin nada más.
 */
final class EventReader {

    /** Evento leído. */
    record Event(String name, String json) {

        JsonNode data() {
            return DocumentControllerTest.MAPPER.readTree(json);
        }

        /** Valor de {@code step}; falla si no es un evento {@code step}. */
        String step() {
            assertThat(name).isEqualTo("step");
            return data().get("step").stringValue();
        }

        private String text() {
            return "event: " + name + "\ndata: " + json + "\n\n";
        }
    }

    private final BufferedReader reader;

    private EventReader(BufferedReader reader) {
        this.reader = reader;
    }

    /** Lector de un flujo que todavía está llegando. */
    static EventReader of(InputStream body) {
        return new EventReader(new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8)));
    }

    /** Todos los eventos de un flujo completo; comprueba que no hay ningún carácter fuera de ellos. */
    static List<Event> parse(String body) {
        EventReader reader = new EventReader(new BufferedReader(new StringReader(body)));
        List<Event> events = reader.remaining();
        assertThat(String.join("", events.stream().map(Event::text).toList())).isEqualTo(body);
        return events;
    }

    /** Siguiente evento, que espera si aún no ha llegado; {@code null} si el flujo ha terminado. */
    Event next() {
        try {
            String event = reader.readLine();
            if (event == null) {
                return null;
            }
            String data = reader.readLine();
            String blank = reader.readLine();
            assertThat(event).startsWith("event: ");
            assertThat(data).startsWith("data: ");
            assertThat(blank).isEmpty();
            return new Event(event.substring("event: ".length()), data.substring("data: ".length()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Eventos que quedan hasta que el servidor cierra el flujo. */
    List<Event> remaining() {
        List<Event> events = new ArrayList<>();
        for (Event event = next(); event != null; event = next()) {
            events.add(event);
        }
        return events;
    }
}
