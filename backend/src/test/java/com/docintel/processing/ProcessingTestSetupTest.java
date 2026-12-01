package com.docintel.processing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Comprobaciones estáticas de la configuración de los tests del procesamiento. La ejecución real de los dos builds
 * (sin y con {@code -Pocr}) y la revisión de {@code target/surefire-reports} se hacen en la verificación final.
 */
class ProcessingTestSetupTest {

    // Spec: pdf-text-extraction / Requirement: Tests del procesamiento sin servicios externos / Scenario: Build por defecto sin Tesseract ni LLM
    @Test
    void elBuildPorDefectoExcluyeLosTestsOcr() throws Exception {
        Element properties = child(pom().getDocumentElement(), "properties");

        assertThat(groups(child(properties, "excludedGroups"))).contains("ocr");
        Tag tag = Class.forName("com.docintel.processing.ocr.TesseractRealOcrTest").getAnnotation(Tag.class);
        assertThat(tag).isNotNull();
        assertThat(tag.value()).isEqualTo("ocr");
    }

    // Spec: pdf-text-extraction / Requirement: Tests del procesamiento sin servicios externos / Scenario: Perfil de OCR
    @Test
    void elPerfilOcrIncluyeLosTestsOcr() throws Exception {
        NodeList profiles = pom().getElementsByTagName("profile");
        Element ocrProfile = null;
        for (int i = 0; i < profiles.getLength(); i++) {
            Element profile = (Element) profiles.item(i);
            if (child(profile, "id").getTextContent().strip().equals("ocr")) {
                ocrProfile = profile;
            }
        }

        assertThat(ocrProfile).isNotNull();
        assertThat(groups(child(child(ocrProfile, "properties"), "excludedGroups"))).doesNotContain("ocr");
    }

    // Spec: pdf-text-extraction / Requirement: Tests del procesamiento sin servicios externos / Scenario: Sin PDF reales en el repositorio
    @Test
    void noHayPdfRealesEnElRepositorio() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src"))) {
            List<Path> pdfs = files.filter(file -> file.getFileName().toString().toLowerCase().endsWith(".pdf"))
                    .toList();
            assertThat(pdfs).isEmpty();
        }
    }

    private static Document pom() throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(Path.of("pom.xml").toFile());
    }

    /** Etiquetas de una lista separada por comas de {@code excludedGroups}. */
    private static List<String> groups(Element excludedGroups) {
        return Stream.of(excludedGroups.getTextContent().split(","))
                .map(String::strip)
                .filter(group -> !group.isEmpty())
                .toList();
    }

    private static Element child(Element parent, String name) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && element.getTagName().equals(name)) {
                return element;
            }
        }
        throw new AssertionError("falta <" + name + "> en <" + parent.getTagName() + ">");
    }
}
