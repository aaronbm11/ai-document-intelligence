package com.docintel.document;

/**
 * Resultado de subir un fichero con {@link DocumentService#submit(byte[], String)}: documento nuevo guardado
 * ({@link Created}), documento ya guardado ({@link Duplicate}), rechazo del PDF ({@link Rejected}) o fallo del LLM
 * ({@link Failed}). Los dos últimos no guardan nada.
 */
public sealed interface SubmissionResult {

    /** El documento es nuevo y se ha guardado. */
    record Created(StoredDocument document) implements SubmissionResult {

        public Created {
            if (document == null) {
                throw new IllegalArgumentException("document no puede ser nulo");
            }
        }
    }

    /** Ya había un documento con el mismo SHA-256: se devuelve tal como se guardó. */
    record Duplicate(StoredDocument document) implements SubmissionResult {

        public Duplicate {
            if (document == null) {
                throw new IllegalArgumentException("document no puede ser nulo");
            }
        }
    }

    /** El pipeline rechazó el fichero; no se guarda nada. */
    record Rejected(PipelineResult.Rejected result) implements SubmissionResult {

        public Rejected {
            if (result == null) {
                throw new IllegalArgumentException("result no puede ser nulo");
            }
        }
    }

    /** Falló una llamada al LLM; no se guarda nada. */
    record Failed(PipelineResult.Failed result) implements SubmissionResult {

        public Failed {
            if (result == null) {
                throw new IllegalArgumentException("result no puede ser nulo");
            }
        }
    }
}
