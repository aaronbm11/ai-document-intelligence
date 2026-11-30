package com.docintel.processing.ocr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.docintel.processing.OcrRequest;
import com.docintel.processing.OcrResult;
import com.docintel.processing.OcrStatus;
import com.docintel.processing.ProcessingProperties;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Adaptador CLI de Tesseract probado con scripts falsos como binario (sin Tesseract real). */
@EnabledOnOs({OS.LINUX, OS.MAC})
class TesseractCliOcrEngineTest {

    private static final Map<String, String> ENV = Map.of("PATH", "/usr/bin:/bin", "HOME", "/home/prueba");
    private static final Set<String> SHELL_VARIABLES = Set.of("PWD", "OLDPWD", "SHLVL", "_");
    private static final BufferedImage IMAGE = new BufferedImage(100, 100, BufferedImage.TYPE_BYTE_GRAY);

    @TempDir
    Path base;

    private Path workDir;
    private Path dumpDir;
    private Path scriptsDir;

    @BeforeEach
    void createDirectories() throws IOException {
        workDir = Files.createDirectory(base.resolve("work"));
        dumpDir = Files.createDirectory(base.resolve("dump"));
        scriptsDir = Files.createDirectory(base.resolve("scripts"));
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Binario inexistente
    @Test
    void binarioInexistente() throws IOException {
        TesseractCliOcrEngine engine = new TesseractCliOcrEngine(
                properties("/ruta/inexistente/tesseract", Duration.ofSeconds(60)), ENV);

        OcrResult result = engine.recognize(new OcrRequest(1, IMAGE, 300));

        assertThat(result.status()).isEqualTo(OcrStatus.UNAVAILABLE);
        assertThat(result.text()).isEmpty();
        assertWorkDirEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Binario que termina bien
    @Test
    void binarioQueTerminaBien() throws IOException {
        Path args = dumpDir.resolve("args.txt");
        Path script = script("ok.sh", """
                for a in "$@"; do printf '%s\\n' "$a" >> '""" + args + """
                '; done
                printf 'TOTAL 181,50\\n'
                exit 0
                """);
        TesseractCliOcrEngine engine = engine(script, Duration.ofSeconds(60), ENV);

        OcrResult result = engine.recognize(new OcrRequest(1, IMAGE, 227));

        assertThat(result.status()).isEqualTo(OcrStatus.SUCCESS);
        assertThat(result.text()).contains("TOTAL 181,50");
        List<String> received = Files.readAllLines(args, StandardCharsets.UTF_8);
        assertThat(received).hasSize(6);
        Path png = Path.of(received.get(0));
        assertThat(png.getFileName().toString()).endsWith(".png");
        assertThat(png.getParent()).isEqualTo(workDir);
        assertThat(received.subList(1, 6)).containsExactly("stdout", "-l", "spa", "--dpi", "227");
        assertWorkDirEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Entorno del proceso sin secretos
    @Test
    void entornoDelProcesoSinSecretos() throws IOException {
        Path envDump = dumpDir.resolve("env.txt");
        Path script = script("env.sh", "/usr/bin/env > '" + envDump + "'\nprintf 'x'\n");
        Map<String, String> parent = Map.of("PATH", "/usr/bin:/bin", "HOME", "/home/prueba",
                "TESSDATA_PREFIX", "/opt/tessdata", "ANTHROPIC_API_KEY", "sk-prueba", "DB_PASSWORD", "secreto",
                "USER", "prueba");
        TesseractCliOcrEngine engine = engine(script, Duration.ofSeconds(60), parent);

        engine.recognize(new OcrRequest(1, IMAGE, 300));

        List<String> environment = Files.readAllLines(envDump, StandardCharsets.UTF_8);
        assertThat(environment).contains("PATH=/usr/bin:/bin", "HOME=/home/prueba", "TESSDATA_PREFIX=/opt/tessdata",
                "LANG=C.UTF-8", "OMP_THREAD_LIMIT=1");
        // El propio /bin/sh añade variables de shell (PWD en dash; SHLVL y _ en bash como sh): no vienen del padre.
        List<String> names = environment.stream()
                .map(line -> line.substring(0, line.indexOf('=')))
                .filter(name -> !SHELL_VARIABLES.contains(name))
                .toList();
        assertThat(names).containsExactlyInAnyOrder("PATH", "HOME", "TESSDATA_PREFIX", "LANG", "OMP_THREAD_LIMIT");
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Binario que termina bien
    @Test
    void temporalesSoloLegiblesPorElPropietarioYNoRecreados() throws IOException {
        assumeTrue(workDir.getFileSystem().supportedFileAttributeViews().contains("posix"),
                "el sistema de ficheros no es POSIX");
        Path pngMode = dumpDir.resolve("png-mode.txt");
        Path allModes = dumpDir.resolve("all-modes.txt");
        Path script = script("modes.sh", """
                mode() { stat -c %a "$1" 2>/dev/null || stat -f %Lp "$1"; }
                mode "$1" > '""" + pngMode + """
                '
                for f in '""" + workDir + """
                '/*; do mode "$f"; done > '""" + allModes + """
                '
                printf 'TOTAL 181,50'
                """);

        OcrResult result = engine(script, Duration.ofSeconds(60), ENV).recognize(new OcrRequest(1, IMAGE, 300));

        assertThat(result.status()).isEqualTo(OcrStatus.SUCCESS);
        assertThat(Files.readString(pngMode).strip()).isEqualTo("600");
        assertThat(Files.readAllLines(allModes)).hasSize(3).containsOnly("600");
        assertWorkDirEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract
    @Test
    void salidaEstandarHastaElTopeSeAcepta() throws IOException {
        Path script = script("max.sh",
                "head -c " + TesseractCliOcrEngine.MAX_OUTPUT_BYTES + " /dev/zero | tr '\\000' 'a'\n");

        OcrResult result = engine(script, Duration.ofSeconds(60), ENV).recognize(new OcrRequest(1, IMAGE, 300));

        assertThat(result.status()).isEqualTo(OcrStatus.SUCCESS);
        assertThat(result.text()).hasSize(TesseractCliOcrEngine.MAX_OUTPUT_BYTES);
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract
    @Test
    void salidaEstandarPorEncimaDelTopeEsUnFallo() throws IOException {
        Path script = script("big.sh",
                "head -c " + (TesseractCliOcrEngine.MAX_OUTPUT_BYTES + 1) + " /dev/zero | tr '\\000' 'a'\n");

        OcrResult result = engine(script, Duration.ofSeconds(60), ENV).recognize(new OcrRequest(1, IMAGE, 300));

        assertThat(result.status()).isEqualTo(OcrStatus.FAILED);
        assertThat(result.text()).isEmpty();
        assertThat(result.detail()).contains("supera el máximo");
        assertWorkDirEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Binario que falla
    @Test
    void salidaDeErrorEnormeSoloAportaUnExtracto() throws IOException {
        Path script = script("noisy.sh",
                "printf 'Failed loading language spa' >&2\n"
                        + "head -c 5000000 /dev/zero | tr '\\000' 'x' >&2\n"
                        + "exit 1\n");

        OcrResult result = engine(script, Duration.ofSeconds(60), ENV).recognize(new OcrRequest(1, IMAGE, 300));

        assertThat(result.status()).isEqualTo(OcrStatus.FAILED);
        assertThat(result.detail()).contains("Failed loading language spa");
        assertThat(Pattern.compile("x{501,}").matcher(result.detail()).find()).isFalse();
        assertWorkDirEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Binario que falla
    @Test
    void binarioQueFalla() throws IOException {
        Path script = script("fail.sh",
                "printf '%s' \"Failed loading language 'spa'" + "x".repeat(2_000) + "\" >&2\nexit 1\n");
        TesseractCliOcrEngine engine = engine(script, Duration.ofSeconds(60), ENV);

        OcrResult result = engine.recognize(new OcrRequest(1, IMAGE, 300));

        assertThat(result.status()).isEqualTo(OcrStatus.FAILED);
        assertThat(result.detail()).contains("Failed loading language 'spa'");
        assertThat(Pattern.compile("x{501,}").matcher(result.detail()).find()).isFalse();
        assertWorkDirEmpty();
    }

    // Spec: pdf-text-extraction / Requirement: Adaptador de OCR con Tesseract / Scenario: Binario que agota el tiempo
    @Test
    void binarioQueAgotaElTiempo() throws IOException {
        Path pidFile = dumpDir.resolve("pid.txt");
        Path script = script("slow.sh", "echo $$ > '" + pidFile + "'\nexec sleep 10\n");
        TesseractCliOcrEngine engine = engine(script, Duration.ofSeconds(1), ENV);

        long start = System.nanoTime();
        OcrResult result = engine.recognize(new OcrRequest(1, IMAGE, 300));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(result.status()).isEqualTo(OcrStatus.TIMEOUT);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(5));
        long pid = Long.parseLong(Files.readString(pidFile).strip());
        Optional<ProcessHandle> handle = ProcessHandle.of(pid);
        assertThat(handle.isEmpty() || !handle.get().isAlive()).isTrue();
        assertWorkDirEmpty();
    }

    private TesseractCliOcrEngine engine(Path script, Duration timeout, Map<String, String> environment) {
        return new TesseractCliOcrEngine(properties(script.toString(), timeout), environment);
    }

    private ProcessingProperties properties(String tesseractPath, Duration timeout) {
        ProcessingProperties d = ProcessingProperties.defaults();
        return new ProcessingProperties(d.maxFileSizeBytes(), d.maxPages(), d.minNativeChars(), d.dpi(),
                d.maxImagePixels(), d.language(), tesseractPath, timeout, workDir);
    }

    private Path script(String name, String body) throws IOException {
        Path script = scriptsDir.resolve(name);
        Files.writeString(script, "#!/bin/sh\n" + body, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
        return script;
    }

    private void assertWorkDirEmpty() throws IOException {
        try (Stream<Path> files = Files.list(workDir)) {
            assertThat(files).isEmpty();
        }
    }
}
