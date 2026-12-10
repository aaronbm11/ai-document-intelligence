package com.docintel.evaluation.dataset;

import com.docintel.evaluation.DatasetLabel;
import com.docintel.evaluation.DatasetManifest;
import com.docintel.evaluation.DatasetReader;
import com.docintel.evaluation.dataset.DeliveryNoteWriter.Spec;
import com.docintel.evaluation.dataset.UnsupportedWriter.Kind;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * Generador determinista del dataset sintético {@code v1} (decisiones 1 y 2 del diseño de add-model-evaluation). Cada
 * documento sale de una única descripción en memoria: el mismo código dibuja el PDF y construye la etiqueta, con la
 * semilla {@value #SEED}. Los escaneados se dibujan igual y después se convierten en imagen.
 */
public final class DatasetGenerator {

    public static final long SEED = 20261209L;
    public static final String VERSION = "v1";

    /**
     * Documento generado.
     *
     * @param nativePdf PDF con el texto dibujado, antes de convertirlo en imagen en los escaneados
     */
    record Generated(String id, boolean pilot, byte[] nativePdf, DatasetLabel label) {}

    /**
     * Documento listo para escribir.
     *
     * @param pdf PDF del dataset (la versión escaneada si {@code label.scanned()})
     * @param nativePdf PDF con el texto que se dibujó antes de convertirlo en imagen (el mismo si no es escaneado)
     */
    public record GeneratedDocument(String id, boolean pilot, byte[] pdf, byte[] nativePdf, DatasetLabel label) {}

    private static final List<Integer> V21 = List.of(21);

    private static InvoiceWriter.Spec invoice(String id, Layout layout, int lines, List<Integer> rates, Integer irpf,
            String... tags) {
        return new InvoiceWriter.Spec(id, layout, lines, rates, irpf, false, false, false, Seeded.NONE, false, false,
                false, List.of(), false, List.of(tags));
    }

    private static List<Object> specs() {
        List<Object> specs = new ArrayList<>();
        specs.add(invoice("inv-01", Layout.A, 2, V21, null, "iva-21"));
        specs.add(new InvoiceWriter.Spec("inv-02", Layout.B, 4, List.of(21, 10), null, false, false, true,
                Seeded.NONE, false, false, false, List.of(), false, List.of("iva-21", "iva-10", "piloto")));
        specs.add(invoice("inv-03", Layout.C, 6, List.of(21, 10, 4), null, "iva-21", "iva-10", "iva-4"));
        specs.add(new InvoiceWriter.Spec("inv-04", Layout.A, 1, V21, 15, true, false, false, Seeded.NONE, false,
                false, false, List.of(), false, List.of("servicios", "iva-21", "irpf-15")));
        specs.add(invoice("inv-05", Layout.B, 2, V21, 7, "iva-21", "irpf-7"));
        specs.add(new InvoiceWriter.Spec("inv-06", Layout.C, 25, V21, null, false, false, false, Seeded.NONE, false,
                false, false, List.of(), true, List.of("iva-21", "varias-paginas", "totales-en-pagina-2")));
        specs.add(new InvoiceWriter.Spec("inv-07", Layout.A, 40, List.of(21, 10), null, false, false, false,
                Seeded.NONE, false, false, false, List.of(18), true, List.of("iva-21", "iva-10", "varias-paginas")));
        specs.add(new InvoiceWriter.Spec("inv-08", Layout.B, 3, V21, null, false, false, false, Seeded.NONE, true,
                true, false, List.of(), false, List.of("iva-21", "fecha-en-letra", "importes-con-miles")));
        specs.add(new InvoiceWriter.Spec("inv-09", Layout.C, 2, V21, null, false, false, false, Seeded.NONE, false,
                false, true, List.of(), false, List.of("iva-21", "sin-serie", "sin-vencimiento", "sin-forma-de-pago")));
        specs.add(new InvoiceWriter.Spec("inv-10", Layout.A, 2, V21, null, false, true, false, Seeded.NONE, false,
                false, false, List.of(), false, List.of("iva-21", "escaneado")));
        specs.add(new InvoiceWriter.Spec("inv-11", Layout.B, 4, List.of(21, 10), null, false, true, false,
                Seeded.NONE, false, false, false, List.of(), false, List.of("iva-21", "iva-10", "escaneado")));
        specs.add(seeded("inv-12", Layout.C, Seeded.BAD_ISSUER_TAX_ID, "nif-invalido"));
        specs.add(seeded("inv-13", Layout.A, Seeded.TOTAL_OFF, "total-incoherente"));
        specs.add(seeded("inv-14", Layout.B, Seeded.DUE_BEFORE_ISSUE, "vencimiento-anterior"));
        specs.add(seeded("inv-15", Layout.C, Seeded.LINES_OFF, "suma-lineas-incoherente"));
        specs.add(new Spec("dn-01", Layout.A, 3, true, true, false, false, true, Seeded.NONE, List.of(),
                List.of("valorado", "con-firma", "piloto")));
        specs.add(new Spec("dn-02", Layout.B, 5, false, true, false, false, false, Seeded.NONE, List.of(),
                List.of("sin-importes", "con-firma")));
        specs.add(new Spec("dn-03", Layout.C, 4, false, false, false, false, false, Seeded.NONE, List.of(),
                List.of("sin-importes", "sin-firma")));
        specs.add(new Spec("dn-04", Layout.A, 20, true, false, false, false, false, Seeded.NONE, List.of(12),
                List.of("valorado", "sin-firma", "varias-paginas")));
        specs.add(new Spec("dn-05", Layout.B, 6, false, true, true, false, false, Seeded.NONE, List.of(),
                List.of("sin-importes", "con-firma", "pedido", "transporte")));
        specs.add(new Spec("dn-06", Layout.C, 3, false, true, false, true, false, Seeded.NONE, List.of(),
                List.of("sin-importes", "con-firma", "escaneado")));
        specs.add(new Spec("dn-07", Layout.A, 3, false, false, false, false, false, Seeded.ZERO_QUANTITY, List.of(),
                List.of("sin-importes", "sin-firma", "error-sembrado", "cantidad-cero")));
        specs.add(new Spec("dn-08", Layout.B, 3, true, true, false, false, false, Seeded.VALUED_TOTAL_OFF, List.of(),
                List.of("valorado", "con-firma", "error-sembrado", "total-incoherente")));
        specs.add(new UnsupportedWriter.Spec("uns-01", Layout.A, Kind.QUOTE, false, List.of("presupuesto")));
        specs.add(new UnsupportedWriter.Spec("uns-02", Layout.B, Kind.LEASE, false,
                List.of("contrato", "varias-paginas")));
        specs.add(new UnsupportedWriter.Spec("uns-03", Layout.C, Kind.REMINDER, true,
                List.of("carta", "escaneado")));
        return specs;
    }

    private static InvoiceWriter.Spec seeded(String id, Layout layout, Seeded seeded, String tag) {
        return new InvoiceWriter.Spec(id, layout, 3, V21, null, false, false, false, seeded, false, false, false,
                List.of(), false, List.of("iva-21", "error-sembrado", tag));
    }

    /** Genera los 26 documentos en el orden del manifiesto. */
    public List<GeneratedDocument> generate() {
        List<GeneratedDocument> documents = new ArrayList<>();
        for (Object spec : specs()) {
            Generated generated = switch (spec) {
                case InvoiceWriter.Spec invoice -> InvoiceWriter.write(invoice, random(invoice.id()), SEED);
                case Spec note -> DeliveryNoteWriter.write(note, random(note.id()), SEED);
                case UnsupportedWriter.Spec other -> UnsupportedWriter.write(other, random(other.id()), SEED);
                default -> throw new IllegalStateException("descripción no prevista: " + spec);
            };
            byte[] pdf = generated.label().scanned()
                    ? PdfCanvas.scan(generated.nativePdf(), generated.id(), SEED)
                    : generated.nativePdf();
            documents.add(new GeneratedDocument(generated.id(), generated.pilot(), pdf, generated.nativePdf(),
                    generated.label()));
        }
        return documents;
    }

    /** Escribe el dataset en la carpeta: un PDF y una etiqueta por documento y el manifiesto. Borra los anteriores. */
    public void writeTo(Path directory) {
        try {
            Files.createDirectories(directory);
            try (Stream<Path> old = Files.list(directory)) {
                for (Path file : old.toList()) {
                    String name = file.getFileName().toString();
                    if (name.endsWith(".pdf") || name.endsWith(".json")) {
                        Files.delete(file);
                    }
                }
            }
            List<DatasetManifest.Entry> entries = new ArrayList<>();
            for (GeneratedDocument document : generate()) {
                String pdf = document.id() + ".pdf";
                String label = document.id() + ".json";
                Files.write(directory.resolve(pdf), document.pdf());
                Files.writeString(directory.resolve(label), DatasetReader.writeLabel(document.label()),
                        StandardCharsets.UTF_8);
                entries.add(new DatasetManifest.Entry(document.id(), pdf, label, sha256(document.pdf()),
                        document.pilot()));
            }
            Files.writeString(directory.resolve("manifest.json"),
                    DatasetReader.writeManifest(new DatasetManifest(VERSION, SEED, entries)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Random random(String id) {
        return new Random(SEED * 1_000_003L + id.hashCode());
    }

    static int pageCount(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
