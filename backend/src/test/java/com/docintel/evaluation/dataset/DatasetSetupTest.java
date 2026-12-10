package com.docintel.evaluation.dataset;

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

/** Configuración estática de la escritura del dataset: etiqueta {@code dataset} y perfiles de Maven. */
class DatasetSetupTest {

    // Spec: evaluation-dataset / Requirement: Escritura del dataset / Scenario: El build por defecto no escribe el dataset
    @Test
    void laEscrituraDelDatasetSoloConSuPerfil() throws Exception {
        Tag tag = DatasetWriteTest.class.getAnnotation(Tag.class);
        assertThat(tag).isNotNull();
        assertThat(tag.value()).isEqualTo("dataset");
        Document pom = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(Path.of("pom.xml").toFile());
        assertThat(groups(child(pom.getDocumentElement(), "properties"))).contains("dataset");
        assertThat(groups(child(profile(pom, "ocr"), "properties"))).contains("dataset");
        assertThat(groups(child(profile(pom, "llm"), "properties"))).contains("dataset");
        assertThat(groups(child(profile(pom, "dataset"), "properties"))).doesNotContain("dataset");
    }

    private static Element profile(Document pom, String id) {
        NodeList profiles = pom.getElementsByTagName("profile");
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
                .map(String::strip).filter(group -> !group.isEmpty()).toList();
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
