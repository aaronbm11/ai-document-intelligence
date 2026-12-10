package com.docintel.evaluation.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Determinismo y metadatos del generador del dataset (en carpetas temporales; no toca el repositorio). */
class DatasetGeneratorTest {

    private static List<Path> files(Path directory) throws Exception {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(directory::relativize).sorted().toList();
        }
    }

    // Spec: evaluation-dataset / Requirement: Generador determinista / Scenario: Dos generaciones idénticas
    @Test
    void dosGeneracionesIdenticas(@TempDir Path first, @TempDir Path second) throws Exception {
        new DatasetGenerator().writeTo(first);
        new DatasetGenerator().writeTo(second);

        List<Path> names = files(first);
        assertThat(names).hasSize(53).isEqualTo(files(second));
        for (Path name : names) {
            assertThat(DatasetGenerator.sha256(Files.readAllBytes(second.resolve(name))))
                    .as(name.toString())
                    .isEqualTo(DatasetGenerator.sha256(Files.readAllBytes(first.resolve(name))));
        }
    }

    // Spec: evaluation-dataset / Requirement: Generador determinista / Scenario: Metadatos fijos del PDF
    @Test
    void metadatosFijosDelPdf() throws Exception {
        byte[] pdf = new DatasetGenerator().generate().getFirst().pdf();

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            Instant fixed = Instant.parse("2026-12-09T00:00:00Z");
            assertThat(info.getCreationDate().toInstant()).isEqualTo(fixed);
            assertThat(info.getModificationDate().toInstant()).isEqualTo(fixed);
            assertThat(info.getProducer()).isEqualTo("docintel-dataset-generator/1");
            assertThat(document.getDocument().getDocumentID()).isNotNull();
            assertThat(document.getDocument().getDocumentID().size()).isEqualTo(2);
        }
    }
}
