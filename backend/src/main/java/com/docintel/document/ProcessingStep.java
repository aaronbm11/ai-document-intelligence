package com.docintel.document;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.LlmModel;
import java.util.Objects;
import java.util.Optional;

/** Paso del procesado que está a punto de empezar. Nunca lleva datos del documento. */
public sealed interface ProcessingStep {

    /** Validación del fichero y lectura de su texto nativo. */
    record PdfReading() implements ProcessingStep {}

    /** OCR de una página: su número en el documento y el total de páginas. */
    record Ocr(int page, int pageCount) implements ProcessingStep {}

    /** Clasificación con el LLM; el modelo está vacío si no se conoce. */
    record Classification(Optional<LlmModel> model) implements ProcessingStep {
        public Classification {
            Objects.requireNonNull(model, "model");
        }
    }

    /** Extracción con el LLM de un documento del tipo detectado; el modelo está vacío si no se conoce. */
    record Extraction(DocumentType documentType, Optional<LlmModel> model) implements ProcessingStep {
        public Extraction {
            Objects.requireNonNull(documentType, "documentType");
            Objects.requireNonNull(model, "model");
        }
    }

    /** Validación en Java de los datos extraídos. */
    record Validation() implements ProcessingStep {}
}
