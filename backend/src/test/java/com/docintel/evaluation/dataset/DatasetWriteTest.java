package com.docintel.evaluation.dataset;

import static org.assertj.core.api.Assertions.assertThat;

import com.docintel.evaluation.DatasetReader;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Escribe el dataset en {@code evaluation/dataset/v1/} del repositorio. Solo con
 * {@code ./mvnw -Pdataset -Dgroups=dataset test} desde {@code backend/}: la etiqueta {@code dataset} está excluida del
 * build por defecto y de los perfiles {@code ocr} y {@code llm}.
 */
@Tag("dataset")
class DatasetWriteTest {

    // Spec: evaluation-dataset / Requirement: Escritura del dataset
    @Test
    void escribeElDatasetDelRepositorio() {
        Path directory = Path.of("..", "evaluation", "dataset", "v1");
        new DatasetGenerator().writeTo(directory);
        assertThat(DatasetReader.read(directory).documents()).hasSize(26);
    }
}
