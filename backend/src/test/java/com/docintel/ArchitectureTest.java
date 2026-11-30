package com.docintel;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

/** Reglas de arquitectura del monolito modular. */
class ArchitectureTest {

    static final List<String> MODULES =
            List.of("document", "processing", "extraction", "validation", "review", "evaluation");

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.docintel");
    }

    @ParameterizedTest
    @FieldSource("MODULES")
    void cadaModuloTieneSuPaquete(String module) {
        assertThatCode(() -> Class.forName("com.docintel." + module + ".package-info"))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @FieldSource("MODULES")
    void ningunModuloUsaElInternalDeOtro(String module) {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel." + module + "..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel." + module + ".internal..")
                .because("un módulo no accede a las clases internas de otro")
                .check(productionClasses);
    }

    // Spec: extraction-schema / Requirement: Independencia del proveedor de LLM / Scenario: Ninguna clase depende de un SDK de LLM
    @Test
    void ningunaClaseFueraDeLosAdaptadoresDependeDeUnSdkDeLlm() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.extraction.adapter..")
                .should().dependOnClassesThat().resideInAPackage("com.anthropic..")
                .because("solo los adaptadores del módulo extraction pueden importar el SDK del LLM")
                .check(productionClasses);
    }
}
