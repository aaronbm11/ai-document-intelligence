package com.docintel.document.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.PostgresTestcontainer;
import com.docintel.extraction.ClassifierOutput;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentType;
import com.docintel.extraction.FakeDocumentClassifier;
import com.docintel.processing.TestPdfs;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Contexto completo con PostgreSQL de Testcontainers y un clasificador de test que anota si hay una transacción
 * activa mientras trabaja: el pipeline (y la llamada al LLM) nunca corre dentro de una transacción. Sin LLM real.
 */
@ImportTestcontainers(PostgresTestcontainer.class)
@SpringBootTest(properties = "docintel.extraction.claude.api-key=")
@AutoConfigureMockMvc
class NoTransactionDuringLlmTest {

    /** Valores de {@code isActualTransactionActive()} anotados por el clasificador, uno por invocación. */
    static final List<Boolean> TRANSACTION_ACTIVE = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class RecordingClassifierConfiguration {

        @Bean
        @Primary
        DocumentClassifier recordingClassifier() {
            FakeDocumentClassifier contract = FakeDocumentClassifier.returning(List.of(DocumentType.UNSUPPORTED),
                    "Contrato");
            return new DocumentClassifier() {
                @Override
                public ClassifierOutput classify(Map<Integer, String> pageTexts) {
                    TRANSACTION_ACTIVE.add(TransactionSynchronizationManager.isActualTransactionActive());
                    return contract.classify(pageTexts);
                }
            };
        }
    }

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTables() {
        jdbc.execute("TRUNCATE document CASCADE");
        TRANSACTION_ACTIVE.clear();
    }

    // Spec: document-persistence / Requirement: Sin transacción durante el LLM / Scenario: Clasificación fuera de transacción
    @Test
    void clasificacionFueraDeTransaccion() {
        MvcTestResult result = mvc.post().uri("/api/documents").multipart()
                .file(DocumentControllerTest.file(TestPdfs.nativeText("CONTRATO DE ARRENDAMIENTO DE LOCAL"),
                        "contrato.pdf"))
                .exchange();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(TRANSACTION_ACTIVE).containsExactly(false);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM document", Integer.class)).isEqualTo(1);
    }
}
