package com.docintel.extraction.adapter.claude;

import com.docintel.extraction.ExtractionFailedException;
import com.docintel.extraction.RawFixtures;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.function.Executable;

/**
 * Base de los tests del adaptador con el servidor HTTP falso: arranca {@link FakeAnthropicApi}, crea «el extractor de
 * prueba» (configuración por defecto con la clave {@code sk-ant-test-0000} y {@code base-url} del servidor falso) y lo
 * cierra todo al acabar. Ningún test llama a la API real.
 */
abstract class FakeApiTestSupport {

    static final String API_KEY = TestClaudeProperties.TEST_API_KEY;

    protected final FakeAnthropicApi api = new FakeAnthropicApi();
    private final List<ClaudeDocumentExtractor> extractors = new ArrayList<>();
    private final List<ClaudeDocumentClassifier> classifiers = new ArrayList<>();

    @AfterEach
    void closeFakeApi() {
        extractors.forEach(ClaudeDocumentExtractor::close);
        classifiers.forEach(ClaudeDocumentClassifier::close);
        api.close();
    }

    /** Configuración del extractor de prueba, para cambiar valores antes de construirlo. */
    protected TestClaudeProperties testProperties() {
        return TestClaudeProperties.forFakeApi(api.baseUrl());
    }

    protected ClaudeDocumentExtractor extractor() {
        return extractor(testProperties());
    }

    protected ClaudeDocumentExtractor extractor(TestClaudeProperties properties) {
        return track(new ClaudeDocumentExtractor(properties.build()));
    }

    protected ClaudeDocumentExtractor extractor(TestClaudeProperties properties, LongSupplier nanoTime) {
        return track(new ClaudeDocumentExtractor(properties.build(), nanoTime, ClaudeDocumentExtractor::createClient));
    }

    /** «El clasificador de prueba»: configuración por defecto con la clave de test y el servidor falso. */
    protected ClaudeDocumentClassifier classifier() {
        return classifier(testProperties(), ClaudeClassificationProperties.defaults());
    }

    protected ClaudeDocumentClassifier classifier(TestClaudeProperties properties,
            ClaudeClassificationProperties classification) {
        return trackClassifier(new ClaudeDocumentClassifier(properties.build(), classification));
    }

    protected ClaudeDocumentClassifier classifier(TestClaudeProperties properties,
            ClaudeClassificationProperties classification, LongSupplier nanoTime) {
        return trackClassifier(new ClaudeDocumentClassifier(properties.build(), classification, nanoTime,
                ClaudeDocumentExtractor::createClient));
    }

    private ClaudeDocumentClassifier trackClassifier(ClaudeDocumentClassifier classifier) {
        classifiers.add(classifier);
        return classifier;
    }

    private ClaudeDocumentExtractor track(ClaudeDocumentExtractor extractor) {
        extractors.add(extractor);
        return extractor;
    }

    static Map<Integer, String> invoicePages() {
        return RawFixtures.pages(RawFixtures.INVOICE_F_2026_001);
    }

    static Map<Integer, String> deliveryNotePages() {
        return RawFixtures.pages(RawFixtures.DELIVERY_NOTE_ALB_0457);
    }

    /** Ejecuta la llamada y devuelve la {@link ExtractionFailedException} que lanza (falla si no lanza ninguna). */
    static ExtractionFailedException failure(Executable call) {
        try {
            call.execute();
        } catch (ExtractionFailedException e) {
            return e;
        } catch (Throwable other) {
            throw new AssertionError("se esperaba ExtractionFailedException y se lanzó " + other, other);
        }
        throw new AssertionError("se esperaba ExtractionFailedException y no se lanzó ninguna excepción");
    }
}
