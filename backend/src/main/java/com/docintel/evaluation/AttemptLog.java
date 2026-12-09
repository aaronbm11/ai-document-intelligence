package com.docintel.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Registro de intentos de una ejecución ({@code <out>/<id>/attempts.jsonl}): una línea JSON por intento, añadida y
 * vaciada al disco ({@code force}) en cuanto llega. Al leer, una última línea cortada o ilegible se ignora con un aviso
 * (el proceso pudo morir a mitad de escribirla); una línea ilegible en medio indica un fichero dañado y se rechaza.
 */
public final class AttemptLog {

    public static final String FILE = "attempts.jsonl";

    /** Intentos leídos y avisos (por ejemplo, una última línea cortada que se ha ignorado). */
    public record ReadResult(List<Attempt> attempts, List<String> warnings) {

        public ReadResult {
            attempts = List.copyOf(attempts);
            warnings = List.copyOf(warnings);
        }
    }

    private AttemptLog() {}

    /**
     * Lee los intentos de un fichero; si no existe, ninguno.
     *
     * @throws IllegalStateException si una línea que no es la última está dañada; el mensaje nombra la carpeta de la
     *     ejecución y el número de línea
     */
    public static ReadResult read(Path file) {
        if (!Files.exists(file)) {
            return new ReadResult(List.of(), List.of());
        }
        List<String> lines = lines(file);
        List<Attempt> attempts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            try {
                attempts.add(Attempt.fromJson(Json.parse(lines.get(i))));
            } catch (IllegalArgumentException e) {
                if (i == lines.size() - 1) {
                    warnings.add("Se ignora la última línea de " + FILE + " de la ejecución " + runName(file)
                            + ": está cortada o es ilegible");
                } else {
                    throw new IllegalStateException("El " + FILE + " de la ejecución " + runName(file)
                            + " tiene una línea dañada (línea " + (i + 1) + "): revisa el fichero antes de seguir");
                }
            }
        }
        return new ReadResult(attempts, warnings);
    }

    /** Añade un intento como una línea y la vacía al disco antes de volver. */
    public static void append(Path file, Attempt attempt) {
        byte[] line = (Json.compact(attempt.toJson()) + "\n").getBytes(StandardCharsets.UTF_8);
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.APPEND)) {
            ByteBuffer buffer = ByteBuffer.wrap(line);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo registrar el intento en " + FILE, e);
        }
    }

    /**
     * Quita una última línea cortada o ilegible (la que {@link #read(Path)} ignora con un aviso), para que el siguiente
     * intento no se escriba pegado a ella. Solo se usa antes de seguir una ejecución confirmada.
     */
    public static void repairTail(Path file) {
        if (!Files.exists(file)) {
            return;
        }
        try {
            byte[] content = Files.readAllBytes(file);
            int end = content.length;
            if (end > 0 && content[end - 1] == '\n') {
                end--;
            }
            int start = end;
            while (start > 0 && content[start - 1] != '\n') {
                start--;
            }
            String last = new String(content, start, end - start, StandardCharsets.UTF_8);
            boolean readable;
            try {
                Attempt.fromJson(Json.parse(last));
                readable = true;
            } catch (IllegalArgumentException e) {
                readable = last.isBlank() && start == end;
            }
            boolean endsWithNewline = content.length == 0 || content[content.length - 1] == '\n';
            if (readable && endsWithNewline) {
                return;
            }
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
                if (readable) {
                    channel.position(content.length);
                    channel.write(ByteBuffer.wrap(new byte[] {'\n'}));
                } else {
                    channel.truncate(start);
                }
                channel.force(true);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo reparar el final de " + FILE, e);
        }
    }

    /**
     * Gasto acumulado de todas las ejecuciones: la suma, en todos los {@code <out>/*}{@code /attempts.jsonl}, del coste
     * de las llamadas y del coste imputado de cada intento. Sin carpeta de salida, 0.
     *
     * @throws IllegalStateException si algún registro tiene una línea dañada en medio (el mensaje nombra la ejecución)
     */
    public static BigDecimal totalSpent(Path out) {
        BigDecimal total = BigDecimal.ZERO;
        for (Path file : allLogs(out)) {
            for (Attempt attempt : read(file).attempts()) {
                total = total.add(attempt.cost());
            }
        }
        return total;
    }

    /** Avisos de todos los registros de la carpeta de salida. */
    public static List<String> warnings(Path out) {
        List<String> warnings = new ArrayList<>();
        for (Path file : allLogs(out)) {
            warnings.addAll(read(file).warnings());
        }
        return warnings;
    }

    private static List<Path> allLogs(Path out) {
        if (!Files.isDirectory(out)) {
            return List.of();
        }
        try (Stream<Path> runs = Files.list(out)) {
            return runs.filter(Files::isDirectory).sorted().map(run -> run.resolve(FILE)).filter(Files::exists)
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo listar la carpeta de salida", e);
        }
    }

    private static List<String> lines(Path file) {
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            List<String> lines = new ArrayList<>(List.of(content.split("\n", -1)));
            if (!lines.isEmpty() && lines.getLast().isEmpty()) {
                lines.removeLast();
            }
            return lines;
        } catch (IOException e) {
            throw new UncheckedIOException("no se pudo leer " + FILE, e);
        }
    }

    private static String runName(Path file) {
        Path parent = file.toAbsolutePath().getParent();
        return parent == null ? "?" : parent.getFileName().toString();
    }
}
