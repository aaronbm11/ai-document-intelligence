package com.docintel.evaluation;

/** Estado final de una orden de evaluación y su código de salida. */
public enum RunStatus {
    /** Plan enseñado sin gastar. */
    PLANNED(0),
    /** Fase terminada (o informe recalculado). */
    COMPLETED(0),
    /** Se niega antes de gastar: argumentos, clave, precios, OCR, estado previo... */
    REFUSED(2),
    /** Parada porque el siguiente par podría pasar el tope. */
    CAP_REACHED(3),
    /** Parada por un fallo transitorio; se reanuda con la misma orden. */
    INTERRUPTED(4),
    /** Parada por credenciales, configuración o una petición rechazada. */
    ABORTED(5);

    private final int exitCode;

    RunStatus(int exitCode) {
        this.exitCode = exitCode;
    }

    public int exitCode() {
        return exitCode;
    }
}
