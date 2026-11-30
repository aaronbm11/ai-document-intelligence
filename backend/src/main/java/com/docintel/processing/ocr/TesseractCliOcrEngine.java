package com.docintel.processing.ocr;

import com.docintel.processing.OcrEngine;
import com.docintel.processing.OcrRequest;
import com.docintel.processing.OcrResult;
import com.docintel.processing.ProcessingProperties;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Adaptador de {@link OcrEngine} que invoca el binario {@code tesseract} por línea de comandos, sin shell, con un
 * entorno mínimo (sin secretos del backend), un tiempo máximo y ficheros temporales que se borran siempre. No lanza
 * excepciones: los fallos se devuelven como {@link OcrResult}.
 */
public final class TesseractCliOcrEngine implements OcrEngine {

    /** Variables que se copian del entorno padre si existen; el resto no llega al proceso hijo. */
    private static final List<String> INHERITED_VARIABLES = List.of("PATH", "HOME", "TESSDATA_PREFIX");
    private static final int MAX_ERROR_EXCERPT = 500;
    /** Bytes de la salida de error que se leen para formar el extracto (4 por carácter UTF-8 como máximo). */
    private static final int MAX_ERROR_BYTES = 4 * MAX_ERROR_EXCERPT;
    /**
     * Tope de la salida estándar de una página (1 MiB). Una página de factura da unos pocos KB; una salida mayor no
     * es texto reconocido fiable y se trata como fallo del OCR.
     */
    static final int MAX_OUTPUT_BYTES = 1024 * 1024;
    private static final long KILL_WAIT_SECONDS = 2;
    private static final FileAttribute<?> OWNER_ONLY =
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));

    private final ProcessingProperties properties;
    private final Map<String, String> environment;

    /**
     * @param properties configuración del procesamiento (binario, idioma, tiempo máximo y directorio de trabajo)
     * @param parentEnvironment entorno del que se copian solo {@code PATH}, {@code HOME} y {@code TESSDATA_PREFIX}
     *     ({@code System.getenv()} en producción)
     */
    public TesseractCliOcrEngine(ProcessingProperties properties, Map<String, String> parentEnvironment) {
        if (properties == null) {
            throw new IllegalArgumentException("properties no puede ser nulo");
        }
        if (parentEnvironment == null) {
            throw new IllegalArgumentException("parentEnvironment no puede ser nulo");
        }
        this.properties = properties;
        Map<String, String> env = new HashMap<>();
        for (String name : INHERITED_VARIABLES) {
            String value = parentEnvironment.get(name);
            if (value != null) {
                env.put(name, value);
            }
        }
        env.put("LANG", "C.UTF-8");
        env.put("OMP_THREAD_LIMIT", "1");
        this.environment = Map.copyOf(env);
    }

    @Override
    public OcrResult recognize(OcrRequest request) {
        int page = request.pageNumber();
        List<Path> temporaryFiles = new ArrayList<>();
        try {
            Path image = createTempFile(".png", temporaryFiles);
            Path stdout = createTempFile(".out", temporaryFiles);
            Path stderr = createTempFile(".err", temporaryFiles);
            // Se escribe sobre el fichero ya creado (sin borrarlo ni recrearlo) para conservar sus permisos, y con
            // caché en memoria para que ImageIO no cree ficheros propios en java.io.tmpdir.
            try (OutputStream out = Files.newOutputStream(image);
                    ImageOutputStream imageOut = new MemoryCacheImageOutputStream(out)) {
                if (!ImageIO.write(request.image(), "png", imageOut)) {
                    return OcrResult.failed("no se pudo escribir la imagen PNG de la página " + page);
                }
            }
            ProcessBuilder builder = new ProcessBuilder(List.of(
                    properties.tesseractPath(), image.toString(), "stdout",
                    "-l", properties.language(), "--dpi", Integer.toString(request.dpi())));
            builder.environment().clear();
            builder.environment().putAll(environment);
            builder.redirectOutput(stdout.toFile());
            builder.redirectError(stderr.toFile());
            Process process;
            try {
                process = builder.start();
            } catch (IOException e) {
                return OcrResult.unavailable("no se pudo ejecutar " + properties.tesseractPath() + " (página "
                        + page + "): " + e.getMessage());
            }
            process.getOutputStream().close();
            return await(process, stdout, stderr, page);
        } catch (IOException | RuntimeException e) {
            return OcrResult.failed("error al preparar el OCR de la página " + page + ": " + e.getMessage());
        } finally {
            for (Path file : temporaryFiles) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                    // Nada más que hacer: el fichero está en el directorio de trabajo configurado.
                }
            }
        }
    }

    private OcrResult await(Process process, Path stdout, Path stderr, int page) throws IOException {
        boolean finished;
        try {
            finished = process.waitFor(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            kill(process);
            Thread.currentThread().interrupt();
            return OcrResult.failed("OCR de la página " + page + " interrumpido");
        }
        if (!finished) {
            kill(process);
            return OcrResult.timeout("tesseract superó el tiempo máximo de " + properties.timeout().toSeconds()
                    + " s en la página " + page);
        }
        int exitCode = process.exitValue();
        if (exitCode != 0) {
            String error = new String(readAtMost(stderr, MAX_ERROR_BYTES), StandardCharsets.UTF_8).strip();
            if (error.length() > MAX_ERROR_EXCERPT) {
                error = error.substring(0, MAX_ERROR_EXCERPT);
            }
            return OcrResult.failed("tesseract terminó con código " + exitCode + " en la página " + page + ": "
                    + error);
        }
        byte[] output = readAtMost(stdout, MAX_OUTPUT_BYTES + 1);
        if (output.length > MAX_OUTPUT_BYTES) {
            return OcrResult.failed("la salida de tesseract en la página " + page + " supera el máximo de "
                    + MAX_OUTPUT_BYTES + " bytes");
        }
        return OcrResult.success(new String(output, StandardCharsets.UTF_8));
    }

    private static byte[] readAtMost(Path file, int maxBytes) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return in.readNBytes(maxBytes);
        }
    }

    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(KILL_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Path createTempFile(String suffix, List<Path> created) throws IOException {
        Path workDir = properties.workDir();
        FileAttribute<?>[] attributes = workDir.getFileSystem().supportedFileAttributeViews().contains("posix")
                ? new FileAttribute<?>[] {OWNER_ONLY}
                : new FileAttribute<?>[0];
        Path file = Files.createTempFile(workDir, "ocr-", suffix, attributes);
        created.add(file);
        return file;
    }
}
