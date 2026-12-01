package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.docintel.processing.ProcessingWarning;
import com.docintel.processing.WarningCode;
import com.docintel.validation.Finding;
import com.docintel.validation.FindingCode;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.support.StaticMessageSource;

/** {@link ApiMessages} con el {@code MessageSource} de la aplicación. */
class ApiMessagesTest {

    // Spec: document-api / Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta / Scenario: Números sin separadores ni redondeo
    @Test
    void numerosSinSeparadoresNiRedondeo() {
        AppMessageSource.run(context -> {
            ApiMessages messages = new ApiMessages(context.getBean(MessageSource.class));
            ProcessingWarning warning = new ProcessingWarning(WarningCode.OCR_PAGE_TOO_LARGE, 1234,
                    "La página 1234 es demasiado grande", List.of("1234", "40000000", "150"));
            Finding finding = Finding.of(FindingCode.CUOTA_IVA_INCOHERENTE, "taxBreakdown[0].amount", "0.0001",
                    "1234567.123456");

            assertThat(messages.warning(warning, Locale.of("es"))).isEqualTo("La página 1234 es demasiado grande para"
                    + " renderizarla con 40000000 píxeles como máximo a 150 DPI o más.");
            assertThat(messages.warning(warning, Locale.of("en")))
                    .isEqualTo("Page 1234 is too large to render with at most 40000000 pixels at 150 DPI or more.");
            for (Locale locale : List.of(Locale.of("es"), Locale.of("en"))) {
                assertThat(messages.finding(finding, locale)).as(locale.toString())
                        .contains("0.0001", "1234567.123456")
                        .doesNotContain("1.234.567", "1,234,567");
            }
        });
    }

    @Test
    void lasClavesProblemSeResuelvenSinArgumentos() {
        AppMessageSource.run(context -> {
            ApiMessages messages = new ApiMessages(context.getBean(MessageSource.class));

            assertThat(messages.problemTitle("not-found", Locale.of("en"))).isEqualTo("Resource not found");
            assertThat(messages.problemDetail("invalid-request", Locale.of("es")))
                    .isEqualTo("La petición debe ser multipart/form-data con el fichero PDF en la parte 'file'.");
        });
    }

    // Spec: document-api / Requirement: Errores como Problem Details
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void claveProblemQueFaltaUsaElErrorInternoDelMismoIdioma(CapturedOutput output) {
        StaticMessageSource source = new StaticMessageSource();
        source.addMessage("problem.internal-error.title", Locale.of("en"), "Internal error");
        source.addMessage("problem.internal-error.detail", Locale.of("en"),
                "Internal error while processing the document");
        source.addMessage("problem.not-found.title", Locale.of("en"), "Resource not found");
        ApiMessages messages = new ApiMessages(source);

        assertThat(messages.problemTitle("not-found", Locale.of("en"))).isEqualTo("Resource not found");
        assertThat(messages.problemDetail("not-found", Locale.of("en")))
                .isEqualTo("Internal error while processing the document");
        assertThat(messages.problemTitle("file-unreadable", Locale.of("en"))).isEqualTo("Internal error");
        assertThat(output.getAll()).contains("WARN", "Falta el texto de la API: clave=problem.not-found.detail",
                "clave=problem.file-unreadable.title");
    }

    @Test
    void sinTextoDelErrorInternoSePropagaLaExcepcion() {
        ApiMessages messages = new ApiMessages(new StaticMessageSource());

        assertThatThrownBy(() -> messages.problemTitle("internal-error", Locale.of("es")))
                .isInstanceOf(NoSuchMessageException.class);
    }
}
