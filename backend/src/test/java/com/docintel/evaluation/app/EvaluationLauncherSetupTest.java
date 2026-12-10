package com.docintel.evaluation.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Configuración estática del lanzador: {@code start-class}, el perfil de Maven {@code eval} y los perfiles de Spring. */
class EvaluationLauncherSetupTest {

    // Spec: model-evaluation / Requirement: Lanzamiento manual / Scenario: Perfil de Maven de la evaluación
    @Test
    void perfilDeMavenDeLaEvaluacion() throws Exception {
        Document pom = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(Path.of("pom.xml").toFile());
        Element properties = child(pom.getDocumentElement(), "properties");
        assertThat(child(properties, "start-class").getTextContent().strip())
                .isEqualTo("com.docintel.BackendApplication");

        Element eval = profile(pom, "eval");
        assertThat(children(eval)).extracting(Element::getTagName).containsExactly("id", "properties");
        List<Element> evalProperties = children(child(eval, "properties"));
        assertThat(evalProperties).hasSize(1);
        assertThat(evalProperties.getFirst().getTagName()).isEqualTo("start-class");
        assertThat(evalProperties.getFirst().getTextContent().strip())
                .isEqualTo("com.docintel.evaluation.app.EvaluationApplication");
    }

    // Spec: model-evaluation / Requirement: Contexto aislado de la demo / Scenario: La demo no carga la evaluación
    @Test
    void todasLasClasesDelLanzadorLlevanElPerfil() {
        for (Class<?> type : List.of(EvaluationApplication.class, EvaluationConfiguration.class,
                EvaluationCommandRunner.class)) {
            Profile profile = type.getAnnotation(Profile.class);
            assertThat(profile).as(type.getSimpleName()).isNotNull();
            assertThat(profile.value()).as(type.getSimpleName()).containsExactly("evaluation");
        }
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

    private static List<Element> children(Element parent) {
        List<Element> children = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                children.add(element);
            }
        }
        return children;
    }

    private static Element child(Element parent, String name) {
        return children(parent).stream().filter(e -> e.getTagName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("falta <" + name + "> en <" + parent.getTagName() + ">"));
    }
}
