package com.docintel.review;

/** Estado de revisión de un documento, independiente de su estado de procesado. */
public enum ReviewStatus {
    /** Nadie tiene que revisarlo, aunque se puede. */
    NOT_REQUIRED,
    /** Pendiente de que una persona lo apruebe o lo rechace. */
    PENDING,
    /** Aprobado por una persona; final. */
    APPROVED,
    /** Rechazado por una persona; final. */
    REJECTED;

    /** Estado de un documento recién guardado, según si su procesado concluyó que necesita revisión. */
    public static ReviewStatus initial(boolean needsReview) {
        return needsReview ? PENDING : NOT_REQUIRED;
    }

    /** ¿Es un estado final, que no admite más acciones? */
    public boolean closed() {
        return this == APPROVED || this == REJECTED;
    }
}
