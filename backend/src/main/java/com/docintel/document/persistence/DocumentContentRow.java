package com.docintel.document.persistence;

/** Nombre original y PDF de un documento. */
record DocumentContentRow(String fileName, byte[] content) {}
