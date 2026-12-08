package com.docintel.document;

/** Ya hay un documento guardado con ese SHA-256. La lanza {@link DocumentRepository#save(NewDocument)}. */
public class DuplicateDocumentException extends RuntimeException {

    private final String sha256;

    public DuplicateDocumentException(String sha256) {
        super("ya hay un documento guardado con el SHA-256 " + sha256);
        this.sha256 = sha256;
    }

    public String sha256() {
        return sha256;
    }
}
