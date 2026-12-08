package com.docintel.document;

/**
 * Recibe un aviso justo antes de empezar cada paso del procesado, en el mismo hilo que lo procesa. Si lanza una
 * excepción, el procesado sigue y no recibe más avisos.
 */
@FunctionalInterface
public interface ProgressListener {

    void onStep(ProcessingStep step);
}
