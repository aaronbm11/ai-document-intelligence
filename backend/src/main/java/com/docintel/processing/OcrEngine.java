package com.docintel.processing;

/**
 * Puerto del motor de OCR. Las implementaciones no deberían lanzar excepciones: los fallos se devuelven como un
 * {@link OcrResult} con estado distinto de {@link OcrStatus#SUCCESS}.
 */
public interface OcrEngine {

    OcrResult recognize(OcrRequest request);
}
