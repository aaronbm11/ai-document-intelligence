package com.docintel.evaluation.app;

import com.docintel.evaluation.EvaluationCommand;
import com.docintel.evaluation.EvaluationRunner;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Ejecuta la orden con los argumentos de la línea de órdenes y traduce el estado final a un código de salida: 0
 * ({@code COMPLETED} o {@code PLANNED}), 2 ({@code REFUSED} o argumentos no válidos), 3 ({@code CAP_REACHED}), 4
 * ({@code INTERRUPTED}) y 5 ({@code ABORTED}).
 */
@Component
@Profile(EvaluationApplication.PROFILE)
public class EvaluationCommandRunner implements ApplicationRunner, ExitCodeGenerator {

    static final int INVALID_ARGUMENTS = 2;

    private final EvaluationRunner runner;
    private int exitCode;

    public EvaluationCommandRunner(EvaluationRunner runner) {
        this.runner = runner;
    }

    @Override
    public void run(ApplicationArguments args) {
        EvaluationCommand command;
        try {
            command = EvaluationCommand.parse(List.of(args.getSourceArgs()));
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
            exitCode = INVALID_ARGUMENTS;
            return;
        }
        EvaluationRunner.RunResult result = runner.run(command);
        exitCode = result.status().exitCode();
        System.out.println("Estado: " + result.status() + " (código de salida " + exitCode + ")");
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
