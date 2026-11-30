package com.docintel.processing;

/**
 * Resultado de procesar un fichero: o bien {@link Processed}, con el documento procesado, o bien {@link Rejected}, con
 * el código de rechazo. Un fichero no aceptable es un resultado esperado, no una excepción.
 */
public sealed interface PdfProcessingOutcome {

    /** El fichero se aceptó y se obtuvo su texto por página. */
    record Processed(ProcessedDocument document) implements PdfProcessingOutcome {

        public Processed {
            if (document == null) {
                throw new IllegalArgumentException("document no puede ser nulo");
            }
        }
    }

    /** El fichero se rechazó; {@code message} explica el motivo en español. */
    record Rejected(RejectionCode code, String message) implements PdfProcessingOutcome {

        public Rejected {
            if (code == null) {
                throw new IllegalArgumentException("code no puede ser nulo");
            }
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("message no puede ser nulo ni estar en blanco");
            }
        }
    }
}
