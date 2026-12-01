package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.ClassifierOutput;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.RawFixtures;
import java.math.BigDecimal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;

/**
 * Prueba real del clasificador contra la API de Anthropic: clasifica la factura sintética {@code F-2026/001} con la
 * configuración por defecto (Haiku 5.5, {@code effort} {@code low}, {@code json_schema}, sin {@code thinking}). Cuesta
 * dinero (menos de 0,001 $), así que lleva la etiqueta {@code llm}: el build por defecto y el perfil {@code ocr} la
 * excluyen y solo se ejecuta con {@code ./mvnw -Pllm -Dgroups=llm test} y la confirmación explícita del usuario. Sin
 * {@code ANTHROPIC_API_KEY} se aborta antes de crear el cliente, sin llamar a nada.
 */
@Tag("llm")
class ClaudeClassifierLiveSmokeTest {

    // Spec: claude-classification / Requirement: Prueba real del clasificador / Scenario: Prueba real del clasificador con confirmación del usuario
    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Perfil llm sin clave
    @Test
    void clasificaLaFacturaConLaApiReal() {
        String apiKey = System.getenv("ANTHROPIC_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            throw new TestAbortedException("ANTHROPIC_API_KEY no está definida: se omite la prueba real del"
                    + " clasificador con Claude (no se ha llamado a la API)");
        }
        ClaudeProperties defaults = ClaudeProperties.defaults();
        ClaudeProperties properties = new ClaudeProperties(apiKey, defaults.baseUrl(), defaults.model(),
                defaults.maxTokens(), defaults.effort(), defaults.timeout(), defaults.maxRetries(),
                defaults.invoicePromptVersion(), defaults.deliveryNotePromptVersion(), defaults.pricing());

        try (ClaudeDocumentClassifier classifier =
                new ClaudeDocumentClassifier(properties, ClaudeClassificationProperties.defaults())) {
            ClassifierOutput output = classifier.classify(RawFixtures.pages(RawFixtures.INVOICE_F_2026_001));

            assertThat(output.classification().candidates()).containsExactly(DocumentType.INVOICE);
            ExtractionMetadata metadata = output.metadata().orElseThrow();
            assertThat(metadata.model()).startsWith("claude-haiku-5-5");
            assertThat(metadata.inputTokens()).isPositive();
            assertThat(metadata.outputTokens()).isPositive();
            assertThat(metadata.estimatedCostUsd()).isGreaterThan(BigDecimal.ZERO);
        }
    }
}
