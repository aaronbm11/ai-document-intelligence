package com.docintel.evaluation;

import java.nio.file.Path;

/** Acceso público a las copias del dataset de prueba para los tests de {@code evaluation.app}. */
public final class EvaluationFakesAccess {

    private EvaluationFakesAccess() {}

    public static Path testDataset(Path target) {
        return EvaluationFakes.testDataset(target);
    }

    public static Path copyDataset(Path target, String... ids) {
        return EvaluationFakes.copyDataset(target, ids);
    }
}
