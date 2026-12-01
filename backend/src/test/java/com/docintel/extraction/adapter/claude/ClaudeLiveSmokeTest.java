package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.extraction.DocumentType;
import com.docintel.extraction.ExtractionMetadata;
import com.docintel.extraction.ExtractionResult;
import com.docintel.extraction.InvoiceExtraction;
import com.docintel.extraction.RawFixtures;
import java.math.BigDecimal;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;

/**
 * Única prueba contra la API real de Anthropic: una extracción de la factura sintética {@code F-2026/001} con la
 * configuración por defecto. Cuesta dinero (unos céntimos), así que lleva la etiqueta {@code llm}: el build por defecto
 * y el perfil {@code ocr} la excluyen y solo se ejecuta con {@code ./mvnw -Pllm -Dgroups=llm test} y la confirmación
 * explícita del usuario. Sin {@code ANTHROPIC_API_KEY} se aborta antes de crear el cliente, sin llamar a nada.
 */
@Tag("llm")
class ClaudeLiveSmokeTest {

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Prueba real con confirmación del usuario
    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Perfil llm sin clave
    @Test
    void extraeLaFacturaConLaApiReal() {
        String apiKey = System.getenv("ANTHROPIC_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            throw new TestAbortedException(
                    "ANTHROPIC_API_KEY no está definida: se omite la prueba real con Claude (no se ha llamado a la API)");
        }
        ClaudeProperties defaults = ClaudeProperties.defaults();
        ClaudeProperties properties = new ClaudeProperties(apiKey, defaults.baseUrl(), defaults.model(),
                defaults.maxTokens(), defaults.effort(), defaults.timeout(), defaults.maxRetries(),
                defaults.invoicePromptVersion(), defaults.deliveryNotePromptVersion(), defaults.pricing());

        try (ClaudeDocumentExtractor extractor = new ClaudeDocumentExtractor(properties)) {
            ExtractionResult result = extractor.extract(
                    DocumentType.INVOICE, RawFixtures.pages(RawFixtures.INVOICE_F_2026_001));

            assertThat(result).isInstanceOfSatisfying(InvoiceExtraction.class, invoice -> {
                assertThat(invoice.number().value()).isEqualTo("F-2026/001");
                assertThat(invoice.total().value()).isEqualByComparingTo("181.50");
            });
            ExtractionMetadata metadata = result.metadata().orElseThrow();
            assertThat(metadata.model()).startsWith("claude-opus-5-5");
            assertThat(metadata.inputTokens()).isPositive();
            assertThat(metadata.outputTokens()).isPositive();
            assertThat(metadata.estimatedCostUsd()).isGreaterThan(BigDecimal.ZERO);
        }
    }
}
