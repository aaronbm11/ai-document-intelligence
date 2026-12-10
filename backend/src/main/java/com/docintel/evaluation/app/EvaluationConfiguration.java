package com.docintel.evaluation.app;

import com.docintel.evaluation.EvaluationRunner;
import com.docintel.extraction.DocumentClassifier;
import com.docintel.extraction.DocumentExtractorFactory;
import com.docintel.processing.PdfTextExtractor;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Bean del ejecutor de la evaluación con los del procesado de PDF y del adaptador de Claude. */
@Configuration
@Profile(EvaluationApplication.PROFILE)
public class EvaluationConfiguration {

    @Bean
    EvaluationRunner evaluationRunner(PdfTextExtractor pdfTextExtractor, DocumentClassifier classifier,
            DocumentExtractorFactory factory) {
        return new EvaluationRunner(pdfTextExtractor, classifier, factory, Clock.systemUTC(), System.out::println);
    }
}
