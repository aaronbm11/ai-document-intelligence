package com.docintel.evaluation.dataset;

import com.docintel.extraction.ExtractedField;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Random;
import java.util.TimeZone;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * Lienzo de PDFBox del generador: dibuja texto con Helvetica estándar (WinAnsiEncoding) de arriba abajo, sabe en qué
 * página cae cada texto (para la {@code page} de la etiqueta) y guarda el PDF con metadatos fijos y un {@code /ID}
 * derivado de la semilla y del id. También convierte un PDF en su versión escaneada.
 */
final class PdfCanvas {

    static final float LEFT = 50;
    static final float TOP = 790;
    static final float BOTTOM = 70;
    static final float LEADING = 14;
    static final float SIZE = 10;
    static final String PRODUCER = "docintel-dataset-generator/1";
    static final ZonedDateTime FIXED_DATE = ZonedDateTime.of(2026, 12, 9, 0, 0, 0, 0, ZoneOffset.UTC);

    /** Solo para medir anchos; nunca se escribe en un PDF. */
    private static final PDType1Font METRICS = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    // Fuentes propias de cada documento: un objeto de fuente compartido entre documentos conserva el número de objeto
    // del primero en que se guardó, y los bytes dejarían de ser reproducibles.
    private final PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    private final PDDocument document = new PDDocument();
    private final List<PDPageContentStream> streams = new ArrayList<>();
    private PDPageContentStream stream;
    private float y;

    PdfCanvas() {
        newPage();
    }

    /** Número de la página actual (desde 1). */
    int page() {
        return streams.size();
    }

    /** Empieza una página nueva. */
    void newPage() {
        try {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            streams.add(stream);
            y = TOP;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Pasa a una página nueva si no caben {@code rows} filas más. */
    void ensureRows(int rows) {
        if (y - rows * LEADING < BOTTOM) {
            newPage();
        }
    }

    /** Baja una fila. */
    void nextRow() {
        y -= LEADING;
    }

    /** Deja {@code rows} filas en blanco. */
    void skip(int rows) {
        y -= rows * LEADING;
    }

    /** Dibuja el texto en la fila actual, sin bajar. */
    void text(float x, String text) {
        draw(regular, SIZE, x, y, text);
    }

    /** Dibuja el texto en la fila actual y baja una fila. */
    void line(float x, String text) {
        ensureRows(1);
        text(x, text);
        nextRow();
    }

    /** Título en negrita y baja dos filas. */
    void title(float x, String text, float size) {
        ensureRows(2);
        draw(bold, size, x, y, text);
        skip(2);
    }

    /** Texto en negrita en la fila actual y baja una fila. */
    void boldLine(float x, String text) {
        ensureRows(1);
        draw(bold, SIZE, x, y, text);
        nextRow();
    }

    /** Párrafo partido en filas que caben en {@code width} puntos. */
    void paragraph(float x, float width, String text) {
        StringBuilder row = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = row.isEmpty() ? word : row + " " + word;
            if (width(candidate) > width && !row.isEmpty()) {
                line(x, row.toString());
                row = new StringBuilder(word);
            } else {
                row = new StringBuilder(candidate);
            }
        }
        if (!row.isEmpty()) {
            line(x, row.toString());
        }
    }

    /** Línea horizontal en la fila actual (no baja). */
    void rule(float x1, float x2) {
        try {
            stream.moveTo(x1, y + LEADING - 3);
            stream.lineTo(x2, y + LEADING - 3);
            stream.stroke();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static float width(String text) {
        try {
            return METRICS.getStringWidth(text) / 1000 * SIZE;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Campo de la etiqueta con su valor, la página actual y la cita. */
    <T> ExtractedField<T> field(T value, String quote) {
        return new ExtractedField<>(value, page(), quote);
    }

    private void draw(PDType1Font font, float size, float x, float baseline, String text) {
        try {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(text);
            stream.endText();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Cierra el lienzo, añade «Página n de N» al pie de cada página y devuelve los bytes del PDF. */
    byte[] finish(String id, long seed, boolean pageFooters) {
        try {
            int total = streams.size();
            for (int i = 0; i < total; i++) {
                PDPageContentStream current = streams.get(i);
                if (pageFooters) {
                    current.beginText();
                    current.setFont(regular, 8);
                    current.newLineAtOffset(480, 40);
                    current.showText("Página " + (i + 1) + " de " + total);
                    current.endText();
                }
                current.close();
            }
            return save(document, id, seed);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            closeQuietly(document);
        }
    }

    /** Guarda con metadatos fijos y un {@code /ID} derivado de la semilla y del id, y cierra el documento. */
    static byte[] save(PDDocument document, String id, long seed) throws IOException {
        PDDocumentInformation info = new PDDocumentInformation();
        Calendar fixed = GregorianCalendar.from(FIXED_DATE);
        fixed.setTimeZone(TimeZone.getTimeZone("UTC"));
        info.setCreationDate(fixed);
        info.setModificationDate(fixed);
        info.setProducer(PRODUCER);
        document.setDocumentInformation(info);
        byte[] digest = sha256((seed + ":" + id).getBytes(StandardCharsets.UTF_8));
        COSArray ids = new COSArray();
        ids.add(new COSString(Arrays.copyOf(digest, 16)));
        ids.add(new COSString(Arrays.copyOfRange(digest, 16, 32)));
        document.getDocument().getTrailer().setItem(COSName.ID, ids);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    /**
     * Versión escaneada de un PDF: cada página se renderiza a 200 ppp en escala de grises, se le añade ruido leve y un
     * giro de como mucho 0,5° (los dos con la semilla) y se guarda como imagen sin pérdida, sin capa de texto.
     */
    static byte[] scan(byte[] nativePdf, String id, long seed) {
        Random random = new Random(seed * 7919 + id.hashCode());
        try (PDDocument source = org.apache.pdfbox.Loader.loadPDF(nativePdf);
                PDDocument scanned = new PDDocument()) {
            PDFRenderer renderer = new PDFRenderer(source);
            for (int i = 0; i < source.getNumberOfPages(); i++) {
                BufferedImage image = noisy(rotate(renderer.renderImageWithDPI(i, 200, ImageType.GRAY),
                        (random.nextDouble() - 0.5) * 1.0), random);
                PDPage page = new PDPage(PDRectangle.A4);
                scanned.addPage(page);
                PDImageXObject xobject = LosslessFactory.createFromImage(scanned, image);
                try (PDPageContentStream content = new PDPageContentStream(scanned, page)) {
                    content.drawImage(xobject, 0, 0, PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight());
                }
            }
            return save(scanned, id, seed);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Gira la imagen {@code degrees} grados (|degrees| ≤ 0,5) alrededor de su centro, con fondo blanco. */
    private static BufferedImage rotate(BufferedImage image, double degrees) {
        BufferedImage rotated = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D graphics = rotated.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, AffineTransform.getRotateInstance(Math.toRadians(degrees),
                    image.getWidth() / 2.0, image.getHeight() / 2.0), null);
        } finally {
            graphics.dispose();
        }
        return rotated;
    }

    /** Ruido leve: motas grises en el 0,2 % de los píxeles. */
    private static BufferedImage noisy(BufferedImage image, Random random) {
        int specks = image.getWidth() * image.getHeight() / 500;
        for (int i = 0; i < specks; i++) {
            int x = random.nextInt(image.getWidth());
            int y = random.nextInt(image.getHeight());
            int gray = 150 + random.nextInt(90);
            image.setRGB(x, y, new Color(gray, gray, gray).getRGB());
        }
        return image;
    }

    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void closeQuietly(PDDocument document) {
        try {
            document.close();
        } catch (IOException e) {
            // Nada que hacer: el documento ya se ha guardado o ha fallado antes.
        }
    }
}
