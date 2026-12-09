package com.docintel.evaluation;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Argumentos de la orden de evaluación.
 *
 * @param run id de la ejecución (carpeta {@code <out>/<run>/})
 * @param confirmSpend si se autoriza gastar; sin ella, {@code pilot} y {@code full} solo enseñan el plan
 * @param maxUsd tope del gasto acumulado de todas las ejecuciones
 */
public record EvaluationCommand(String run, Phase phase, boolean confirmSpend, BigDecimal maxUsd, Path dataset,
        Path out) {

    public static final BigDecimal DEFAULT_MAX_USD = new BigDecimal("4.00");
    public static final BigDecimal MAX_MAX_USD = new BigDecimal("4.50");
    public static final Path DEFAULT_DATASET = Path.of("../evaluation/dataset/v1");
    public static final Path DEFAULT_OUT = Path.of("../docs/evaluacion");
    private static final Pattern RUN = Pattern.compile("^[a-z0-9][a-z0-9-]{0,63}$");

    public EvaluationCommand {
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(maxUsd, "maxUsd");
        Objects.requireNonNull(dataset, "dataset");
        Objects.requireNonNull(out, "out");
    }

    /**
     * Interpreta los argumentos.
     *
     * @throws IllegalArgumentException si falta uno obligatorio, sobra o se repite alguno, o un valor no es válido; el
     *     mensaje nombra el argumento
     */
    public static EvaluationCommand parse(List<String> args) {
        String run = null;
        Phase phase = null;
        boolean confirm = false;
        BigDecimal maxUsd = DEFAULT_MAX_USD;
        Path dataset = DEFAULT_DATASET;
        Path out = DEFAULT_OUT;
        Set<String> seen = new HashSet<>();
        for (String arg : args) {
            int equals = arg.indexOf('=');
            String name = equals < 0 ? arg : arg.substring(0, equals);
            String value = equals < 0 ? null : arg.substring(equals + 1);
            if (!seen.add(name)) {
                throw invalid(name, "está repetido");
            }
            switch (name) {
                case "--run" -> {
                    String text = require(name, value);
                    if (!RUN.matcher(text).matches()) {
                        throw invalid(name, "debe cumplir " + RUN.pattern());
                    }
                    run = text;
                }
                case "--phase" -> {
                    String text = require(name, value);
                    phase = switch (text) {
                        case "pilot", "full", "report" -> Phase.valueOf(text.toUpperCase(Locale.ROOT));
                        default -> throw invalid(name, "debe ser pilot, full o report");
                    };
                }
                case "--confirm-spend" -> {
                    if (value != null) {
                        throw invalid(name, "no lleva valor");
                    }
                    confirm = true;
                }
                case "--max-usd" -> {
                    String text = require(name, value);
                    BigDecimal parsed;
                    try {
                        parsed = new BigDecimal(text);
                    } catch (NumberFormatException e) {
                        throw invalid(name, "debe ser un número decimal");
                    }
                    if (parsed.signum() <= 0 || parsed.compareTo(MAX_MAX_USD) > 0) {
                        throw invalid(name, "debe ser mayor que 0 y como mucho " + MAX_MAX_USD.toPlainString());
                    }
                    maxUsd = parsed;
                }
                case "--dataset" -> dataset = Path.of(require(name, value));
                case "--out" -> out = Path.of(require(name, value));
                default -> throw invalid(name, "es desconocido");
            }
        }
        if (run == null) {
            throw invalid("--run", "es obligatorio");
        }
        if (phase == null) {
            throw invalid("--phase", "es obligatorio");
        }
        if (confirm && phase == Phase.REPORT) {
            throw invalid("--confirm-spend", "no se admite con --phase=report");
        }
        return new EvaluationCommand(run, phase, confirm, maxUsd, dataset, out);
    }

    private static String require(String name, String value) {
        if (value == null || value.isBlank()) {
            throw invalid(name, "necesita un valor");
        }
        return value;
    }

    private static IllegalArgumentException invalid(String name, String problem) {
        return new IllegalArgumentException("Argumento no válido " + name + ": " + problem);
    }
}
