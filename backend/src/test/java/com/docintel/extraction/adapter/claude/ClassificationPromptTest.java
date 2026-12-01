package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Prompt versionado de clasificación ({@code prompts/classification/v1.md}). */
class ClassificationPromptTest {

    static final String CLASSIFY = "Clasifica el documento como INVOICE (factura), DELIVERY_NOTE (albarán) o"
            + " UNSUPPORTED (cualquier otro documento).";
    static final String SINGLE_CANDIDATE = "Devuelve un único candidato si el tipo está claro; devuelve varios"
            + " candidatos solo si dudas entre ellos.";
    static final String EXCERPT = "Recibes solo un extracto: las primeras páginas con texto del documento.";
    static final String REASON = "reason explica en una frase en español en qué te basas.";

    // Spec: claude-classification / Requirement: Prompt de clasificación versionado / Scenario: Frases obligatorias de clasificación
    @Test
    void frasesObligatoriasDeClasificacion() {
        String prompt = PromptsTest.readUtf8("prompts/classification/v1.md");

        assertThat(prompt).contains(CLASSIFY, SINGLE_CANDIDATE, EXCERPT, REASON, PromptsTest.DOCUMENT_IS_DATA);
        assertThat(prompt).contains("candidates", "reason");
    }

    // Spec: claude-classification / Requirement: Prompt de clasificación versionado
    @Test
    void elCatalogoCargaElPromptDeClasificacionYSuVersion() {
        PromptCatalog.Prompt prompt = PromptCatalog.loadClassification("v1");

        assertThat(prompt.version()).isEqualTo("classification/v1");
        assertThat(prompt.text()).isEqualTo(PromptsTest.readUtf8("prompts/classification/v1.md"));
    }

    // Spec: claude-classification / Requirement: Prompt de clasificación versionado / Scenario: Versión de prompt de clasificación inexistente
    @Test
    void elCatalogoRechazaUnaVersionDeClasificacionInexistente() {
        assertThatThrownBy(() -> PromptCatalog.loadClassification("v9"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("prompts/classification/v9.md");
    }
}
