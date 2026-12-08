package com.docintel.document;

import static com.docintel.document.PipelineFixtures.CLASSIFICATION_METADATA;
import static com.docintel.document.PipelineFixtures.EXTRACTION_METADATA;
import static com.docintel.document.PipelineFixtures.INVOICE_REASON;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.extraction.FakeDocumentExtractor;
import com.docintel.extraction.RawFixtures;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Datos comunes de los tests de la persistencia: «la factura completa» como {@link PipelineResult.Completed}, el reloj
 * fijo y el generador de ids de la spec {@code document-persistence}. Ningún test llama a un LLM real.
 */
public final class PersistenceFixtures {

    /** Reloj fijo de «el servicio de prueba». */
    public static final Instant NOW = Instant.parse("2026-12-02T10:00:00.123456789Z");
    /** Hora del reloj truncada a microsegundos, la que se guarda. */
    public static final Instant CREATED_AT = Instant.parse("2026-12-02T10:00:00.123456Z");
    public static final UUID ID_1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
    public static final UUID ID_2 = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private PersistenceFixtures() {}

    public static Clock fixedClock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    /** Generador que devuelve {@link #ID_1} y después {@link #ID_2}; falla si se le pide un tercero. */
    public static CountingIds ids() {
        return new CountingIds(List.of(ID_1, ID_2));
    }

    /** Clasificador falso de «la factura completa», con los metadatos de clasificación. */
    public static FakeDocumentClassifier invoiceClassifier() {
        return FakeDocumentClassifier.returning(List.of(DocumentType.INVOICE), INVOICE_REASON)
                .withMetadata(CLASSIFICATION_METADATA);
    }

    /** Extractor falso de «la factura completa», con los metadatos de extracción. */
    public static FakeDocumentExtractor invoiceExtractor() {
        return FakeDocumentExtractor.fromFixture(RawFixtures.INVOICE_F_2026_001).withMetadata(EXTRACTION_METADATA);
    }

    /** Resultado de «la factura completa» para ese PDF, con el nombre {@code "factura.pdf"}. */
    public static PipelineResult.Completed completeInvoice(byte[] pdf) {
        return completed(PipelineFixtures.pipeline(invoiceClassifier(), invoiceExtractor()), pdf, "factura.pdf");
    }

    /** Lleva el PDF por el pipeline y exige un resultado completado. */
    public static PipelineResult.Completed completed(DocumentPipeline pipeline, byte[] pdf, String fileName) {
        PipelineResult result = pipeline.process(pdf, fileName);
        if (!(result instanceof PipelineResult.Completed completed)) {
            throw new AssertionError("se esperaba un resultado completado: " + result);
        }
        return completed;
    }

    /** Generador de ids de una lista fija que cuenta cuántas veces se ha usado. */
    public static final class CountingIds implements Supplier<UUID> {

        private final Iterator<UUID> ids;
        private int calls;

        CountingIds(List<UUID> ids) {
            this.ids = ids.iterator();
        }

        @Override
        public synchronized UUID get() {
            calls++;
            return ids.next();
        }

        public synchronized int calls() {
            return calls;
        }
    }
}
