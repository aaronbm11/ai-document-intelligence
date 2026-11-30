package com.docintel.processing;

/** Motivo por el que un fichero no se acepta para procesarlo. */
public enum RejectionCode {
    /** Supera el tamaño máximo configurado. */
    TOO_LARGE,
    /** No empieza por la firma {@code %PDF-}. */
    NOT_A_PDF,
    /** Exige contraseña de usuario para abrirse. */
    ENCRYPTED,
    /** PDFBox no consigue abrirlo o extraer su texto. */
    UNREADABLE,
    /** No tiene ninguna página. */
    NO_PAGES,
    /** Supera el número máximo de páginas configurado. */
    TOO_MANY_PAGES
}
