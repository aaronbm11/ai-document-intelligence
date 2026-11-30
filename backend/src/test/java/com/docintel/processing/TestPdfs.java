package com.docintel.processing;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Genera en memoria los PDF de prueba con PDFBox. Ningún test usa documentos reales ni ficheros {@code .pdf} del
 * repositorio.
 */
public final class TestPdfs {

    /** A4 en puntos enteros (595 × 842), como en los escenarios. */
    public static final PDRectangle A4 = new PDRectangle(595, 842);
    /** A1 en puntos enteros (1 684 × 2 384). */
    public static final PDRectangle A1 = new PDRectangle(1684, 2384);
    /** Tamaño máximo de página que admite PDF (14 400 × 14 400 pt). */
    public static final PDRectangle MAX_PDF_PAGE = new PDRectangle(14400, 14400);

    /** Altura en píxeles de la letra del texto dibujado en las imágenes. */
    public static final int IMAGE_FONT_PIXELS = 48;

    private static final float FONT_SIZE = 12;
    private static final float LEADING = 16;

    private TestPdfs() {}

    public static Builder builder() {
        return new Builder();
    }

    /** PDF A4 con una página de texto nativo por argumento (las líneas se separan con {@code "\n"}). */
    public static byte[] nativeText(String... pageTexts) {
        Builder builder = builder();
        for (String text : pageTexts) {
            builder.nativePage(text);
        }
        return builder.build();
    }

    /** PDF de {@code pages} páginas A4 en blanco. */
    public static byte[] blank(int pages) {
        Builder builder = builder();
        for (int i = 0; i < pages; i++) {
            builder.blankPage();
        }
        return builder.build();
    }

    /** PDF sin ninguna página. */
    public static byte[] noPages() {
        return builder().build();
    }

    /** PDF de 3 páginas: la 1 y la 3 con texto nativo y la 2 con solo una imagen de {@code "TOTAL 181,50"}. */
    public static byte[] threePagesWithScannedSecond() {
        return builder()
                .nativePage("Factura F-2026/001")
                .scannedPage("TOTAL 181,50")
                .nativePage("Gracias por su confianza")
                .build();
    }

    /** Imagen en gris con el texto dibujado en negro sobre blanco con Java2D. */
    public static BufferedImage textImage(String text) {
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, IMAGE_FONT_PIXELS);
        int width = Math.max(200, IMAGE_FONT_PIXELS * text.length());
        int height = IMAGE_FONT_PIXELS * 3;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.setColor(Color.BLACK);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(font);
            g.drawString(text, IMAGE_FONT_PIXELS / 2, IMAGE_FONT_PIXELS * 2);
        } finally {
            g.dispose();
        }
        return image;
    }

    /** Constructor de PDF página a página. */
    public static final class Builder {

        private interface PageSpec {
            void write(PDDocument document) throws IOException;
        }

        private final List<PageSpec> pages = new ArrayList<>();

        private Builder() {}

        /** Página A4 con texto nativo en Helvetica; cada {@code "\n"} empieza una línea debajo. */
        public Builder nativePage(String text) {
            pages.add(document -> {
                PDPage page = new PDPage(A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    writeText(content, text, 800);
                }
            });
            return this;
        }

        /** Página A4 con solo una imagen del texto (sin texto nativo). */
        public Builder scannedPage(String imageText) {
            return scannedPage(imageText, A4);
        }

        /** Página del tamaño indicado con solo una imagen del texto (sin texto nativo). */
        public Builder scannedPage(String imageText, PDRectangle size) {
            pages.add(document -> {
                PDPage page = new PDPage(size);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    drawImage(document, content, imageText, size);
                }
            });
            return this;
        }

        /** Página A4 con texto nativo y, debajo, una imagen del texto indicado. */
        public Builder nativeWithImagePage(String nativeText, String imageText) {
            pages.add(document -> {
                PDPage page = new PDPage(A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    writeText(content, nativeText, 800);
                    drawImage(document, content, imageText, A4);
                }
            });
            return this;
        }

        /** Página A4 sin contenido. */
        public Builder blankPage() {
            pages.add(document -> document.addPage(new PDPage(A4)));
            return this;
        }

        public byte[] build() {
            return save(null);
        }

        /** Guarda el PDF cifrado (AES 256) con las contraseñas indicadas; la de usuario puede ser vacía. */
        public byte[] buildEncrypted(String userPassword, String ownerPassword) {
            StandardProtectionPolicy policy =
                    new StandardProtectionPolicy(ownerPassword, userPassword, new AccessPermission());
            policy.setEncryptionKeyLength(256);
            return save(policy);
        }

        private byte[] save(StandardProtectionPolicy policy) {
            try (PDDocument document = new PDDocument()) {
                for (PageSpec page : pages) {
                    page.write(document);
                }
                if (policy != null) {
                    document.protect(policy);
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                document.save(out);
                return out.toByteArray();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static void writeText(PDPageContentStream content, String text, float top) throws IOException {
            content.beginText();
            content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), FONT_SIZE);
            content.newLineAtOffset(50, top);
            boolean first = true;
            for (String line : text.split("\n", -1)) {
                if (!first) {
                    content.newLineAtOffset(0, -LEADING);
                }
                content.showText(line);
                first = false;
            }
            content.endText();
        }

        /**
         * Dibuja la imagen del texto a 300 píxeles por pulgada (1 píxel = 0,24 pt), de modo que al renderizar a 300
         * DPI la letra mide {@link #IMAGE_FONT_PIXELS} píxeles. Queda en la parte superior de la página, bajo el
         * texto nativo.
         */
        private static void drawImage(PDDocument document, PDPageContentStream content, String text, PDRectangle size)
                throws IOException {
            BufferedImage image = textImage(text);
            PDImageXObject xObject = LosslessFactory.createFromImage(document, image);
            float scale = 72f / 300f;
            float width = image.getWidth() * scale;
            float height = image.getHeight() * scale;
            content.drawImage(xObject, 50, size.getHeight() - 100 - height, width, height);
        }
    }
}
