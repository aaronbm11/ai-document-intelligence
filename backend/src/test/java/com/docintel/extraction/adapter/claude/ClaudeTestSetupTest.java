package com.docintel.extraction.adapter.claude;

import static org.assertj.core.api.Assertions.assertThat;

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
 * Comprobaciones estáticas de cómo se excluye la prueba real con el LLM. La ejecución de los builds y la revisión de
 * {@code target/surefire-reports} se hacen en la verificación final.
 */
class ClaudeTestSetupTest {

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Build por defecto sin la prueba real
    @Test
    void elBuildPorDefectoExcluyeLaPruebaReal() throws Exception {
        assertThat(groups(child(pom().getDocumentElement(), "properties"))).contains("llm", "ocr");
        Tag tag = ClaudeLiveSmokeTest.class.getAnnotation(Tag.class);
        assertThat(tag).isNotNull();
        assertThat(tag.value()).isEqualTo("llm");
    }

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Perfil de OCR sin la prueba real
    @Test
    void elPerfilOcrExcluyeLaPruebaReal() throws Exception {
        // add-model-evaluation (tarea 4.1): el perfil ocr también excluye la escritura del dataset.
        assertThat(groups(child(profile("ocr"), "properties"))).containsExactly("llm", "dataset");
    }

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Perfil llm sin clave
    @Test
    void elPerfilLlmIncluyeLaPruebaRealYExcluyeLosTestsOcr() throws Exception {
        // add-model-evaluation (tarea 4.1): el perfil llm también excluye la escritura del dataset.
        assertThat(groups(child(profile("llm"), "properties"))).containsExactly("ocr", "dataset");
    }

    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Build por defecto sin la prueba real
    // Spec: claude-extraction / Requirement: Tests del adaptador sin LLM real / Scenario: Perfil de OCR sin la prueba real
    // Spec: claude-classification / Requirement: Prueba real del clasificador
    @Test
    void laPruebaRealDelClasificadorLlevaLaEtiquetaLlm() {
        Tag tag = ClaudeClassifierLiveSmokeTest.class.getAnnotation(Tag.class);

        assertThat(tag).isNotNull();
        assertThat(tag.value()).isEqualTo("llm");
    }

    private static Element profile(String id) throws Exception {
        NodeList profiles = pom().getElementsByTagName("profile");
        for (int i = 0; i < profiles.getLength(); i++) {
            Element profile = (Element) profiles.item(i);
            if (child(profile, "id").getTextContent().strip().equals(id)) {
                return profile;
            }
        }
        throw new AssertionError("falta el perfil " + id);
    }

    private static List<String> groups(Element properties) {
        return Stream.of(child(properties, "excludedGroups").getTextContent().split(","))
                .map(String::strip)
                .filter(group -> !group.isEmpty())
                .toList();
    }

    private static Document pom() throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(Path.of("pom.xml").toFile());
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
