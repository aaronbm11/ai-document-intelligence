package com.docintel.document.persistence;

import java.util.UUID;

/** Columnas de {@code llm_call} que lee la lista. Los nombres son los de las propiedades de {@link LlmCallEntity}. */
record LlmCallRow(UUID documentId, String stage, String provider, String model) {}
