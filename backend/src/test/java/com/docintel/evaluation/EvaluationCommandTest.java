package com.docintel.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Argumentos de la orden de evaluación. */
class EvaluationCommandTest {

    private static EvaluationCommand parse(String... args) {
        return EvaluationCommand.parse(List.of(args));
    }

    // Spec: model-evaluation / Requirement: Argumentos de la orden / Scenario: Valores por defecto
    @Test
    void valoresPorDefecto() {
        EvaluationCommand command = parse("--run=2026-12-10", "--phase=pilot");

        assertThat(command.run()).isEqualTo("2026-12-10");
        assertThat(command.phase()).isEqualTo(Phase.PILOT);
        assertThat(command.confirmSpend()).isFalse();
        assertThat(command.maxUsd()).isEqualByComparingTo("4.00");
        assertThat(command.dataset()).isEqualTo(Path.of("../evaluation/dataset/v1"));
        assertThat(command.out()).isEqualTo(Path.of("../docs/evaluacion"));
    }

    // Spec: model-evaluation / Requirement: Argumentos de la orden / Scenario: Valores límite del tope
    @Test
    void valoresLimiteDelTope() {
        assertThat(parse("--run=r1", "--phase=full", "--max-usd=4.50").maxUsd()).isEqualByComparingTo("4.50");
        assertThat(parse("--run=r1", "--phase=full", "--max-usd=0.01").maxUsd()).isEqualByComparingTo("0.01");
        EvaluationCommand all = parse("--run=r1", "--phase=report", "--dataset=/tmp/d", "--out=o");
        assertThat(all.phase()).isEqualTo(Phase.REPORT);
        assertThat(all.dataset()).isEqualTo(Path.of("/tmp/d"));
        assertThat(parse("--phase=full", "--run=r1", "--confirm-spend").confirmSpend()).isTrue();
    }

    // Spec: model-evaluation / Requirement: Argumentos rechazados / Scenario: Argumentos no válidos
    @Test
    void argumentosNoValidos() {
        Map<List<String>, String> cases = Map.ofEntries(
                Map.entry(List.of("--phase=pilot"), "--run"),
                Map.entry(List.of("--run=../x", "--phase=pilot"), "--run"),
                Map.entry(List.of("--run=Run1", "--phase=pilot"), "--run"),
                Map.entry(List.of("--run=r1"), "--phase"),
                Map.entry(List.of("--run=r1", "--phase=todo"), "--phase"),
                Map.entry(List.of("--run=r1", "--phase=pilot", "--max-usd=4.51"), "--max-usd"),
                Map.entry(List.of("--run=r1", "--phase=pilot", "--max-usd=0"), "--max-usd"),
                Map.entry(List.of("--run=r1", "--phase=pilot", "--max-usd=abc"), "--max-usd"),
                Map.entry(List.of("--run=r1", "--phase=pilot", "--confirm-spend=true"), "--confirm-spend"),
                Map.entry(List.of("--run=r1", "--phase=report", "--confirm-spend"), "--confirm-spend"),
                Map.entry(List.of("--run=r1", "--phase=pilot", "--modelo=opus"), "--modelo"),
                Map.entry(List.of("--run=r1", "--run=r2", "--phase=pilot"), "--run"));
        cases.forEach((args, argument) -> assertThatThrownBy(() -> EvaluationCommand.parse(args))
                .as(args.toString())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(argument));
    }
}
