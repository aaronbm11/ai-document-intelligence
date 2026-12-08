package com.docintel;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.text.MessageFormat;
import java.util.List;
import java.util.ResourceBundle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.MessageSourceAccessor;
import org.springframework.web.servlet.LocaleResolver;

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
    void ningunaClaseFueraDelAdaptadorDeClaudeDependeDeUnSdkDeLlm() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.extraction.adapter.claude..")
                .should().dependOnClassesThat().resideInAPackage("com.anthropic..")
                .because("solo el adaptador de Claude del módulo extraction puede importar el SDK del LLM")
                .check(productionClasses);
    }

    // Spec: extraction-schema / Requirement: Independencia del proveedor de LLM / Scenario: Jackson 2 solo en el adaptador
    @Test
    void jackson2SoloEnElAdaptadorDeClaude() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.extraction.adapter.claude..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.fasterxml.jackson.core..", "com.fasterxml.jackson.databind..")
                .because("el resto del proyecto usa Jackson 3; Jackson 2 solo lo trae el SDK de Anthropic")
                .check(productionClasses);
    }

    // Spec: pdf-text-extraction / Requirement: Independencia del módulo de procesamiento / Scenario: Reglas de arquitectura del módulo
    @Test
    void processingNoDependeDeExtractionValidationNiDeUnSdkDeLlm() {
        noClasses()
                .that().resideInAPackage("com.docintel.processing..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.docintel.extraction..", "com.docintel.validation..", "com.anthropic..")
                .because("processing solo produce el texto por página; la unión con extraction es de la orquestación")
                .check(productionClasses);
    }

    // Spec: pdf-text-extraction / Requirement: Independencia del módulo de procesamiento / Scenario: Reglas de arquitectura del módulo
    @Test
    void extractionYValidationNoDependenDeProcessing() {
        noClasses()
                .that().resideInAnyPackage("com.docintel.extraction..", "com.docintel.validation..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.processing..")
                .because("extraction y validation trabajan sobre el texto por página, no sobre el PDF")
                .check(productionClasses);
    }

    // Spec: pdf-text-extraction / Requirement: Independencia del módulo de procesamiento / Scenario: Reglas de arquitectura del módulo
    @Test
    void soloProcessingDependeDePdfBox() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.processing..")
                .should().dependOnClassesThat().resideInAPackage("org.apache.pdfbox..")
                .because("PDFBox es un detalle del módulo processing")
                .check(productionClasses);
    }

    // Spec: document-pipeline / Requirement: Independencia del módulo document / Scenario: Reglas de arquitectura de document
    @Test
    void ningunModuloDependeDeDocument() {
        noClasses()
                .that().resideInAnyPackage("com.docintel.processing..", "com.docintel.extraction..",
                        "com.docintel.validation..", "com.docintel.review..", "com.docintel.evaluation..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.document..")
                .because("document es la capa superior que orquesta el flujo: nadie depende de él")
                .check(productionClasses);
    }

    // Spec: document-pipeline / Requirement: Independencia del módulo document / Scenario: Reglas de arquitectura de document
    @Test
    void elNucleoDeDocumentNoDependeDeSpringJacksonNiDelSdk() {
        noClasses()
                .that().resideInAPackage("com.docintel.document")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..",
                        "tools.jackson..", "com.fasterxml.jackson..", "com.anthropic..")
                .because("el pipeline es lógica de negocio testeable sin Spring")
                .check(productionClasses);
    }

    // Spec: document-pipeline / Requirement: Independencia del módulo document / Scenario: Reglas de arquitectura de document
    @Test
    void soloDocumentApiUsaSpringWebYServlet() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.document.api..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "jakarta.servlet..")
                .because("la API REST es el único punto de entrada web")
                .check(productionClasses);
    }

    // Spec: document-pipeline / Requirement: Independencia del módulo document / Scenario: Reglas de arquitectura de document
    @Test
    void documentNoDependeDeLosAdaptadoresDeExtraction() {
        noClasses()
                .that().resideInAPackage("com.docintel.document..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.extraction.adapter..")
                .because("el pipeline solo conoce los puertos DocumentClassifier y DocumentExtractor")
                .check(productionClasses);
    }

    // Spec: document-api / Requirement: Traducción solo en la API / Scenario: Regla de arquitectura de la traducción
    @Test
    void laTraduccionSoloViveEnDocumentApi() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.document.api..")
                // areAssignableTo cubre también las implementaciones y los envoltorios (ResourceBundleMessageSource,
                // AcceptHeaderLocaleResolver, PropertyResourceBundle…), no solo las interfaces.
                .should().dependOnClassesThat().areAssignableTo(MessageSource.class)
                .orShould().dependOnClassesThat().areAssignableTo(MessageSourceAccessor.class)
                .orShould().dependOnClassesThat().areAssignableTo(LocaleResolver.class)
                .orShould().dependOnClassesThat().areAssignableTo(ResourceBundle.class)
                .orShould().dependOnClassesThat().resideInAPackage("org.springframework.context.i18n..")
                .orShould().dependOnClassesThat().areAssignableTo(LocaleContextHolder.class)
                .orShould().dependOnClassesThat().areAssignableTo(MessageFormat.class)
                .because("validation, processing, extraction y el núcleo de document no conocen idiomas ni plantillas")
                .check(productionClasses);
    }

    // Spec: document-persistence / Requirement: Arquitectura de la persistencia / Scenario: Reglas de arquitectura de la persistencia
    @Test
    void soloDocumentPersistenceUsaJpaSpringDataTransaccionesNiHibernate() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.document.persistence..")
                .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..",
                        "org.springframework.data..", "org.springframework.dao..",
                        "org.springframework.transaction..", "org.hibernate..")
                .because("JPA, Spring Data, las transacciones e Hibernate son detalles del adaptador de persistencia")
                .check(productionClasses);
    }

    // Spec: document-persistence / Requirement: Arquitectura de la persistencia / Scenario: Reglas de arquitectura de la persistencia
    @Test
    void documentPersistenceYDocumentApiNoDependenUnoDelOtro() {
        noClasses()
                .that().resideInAPackage("com.docintel.document.persistence..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.document.api..")
                .because("el formato guardado no es el DTO de la API")
                .check(productionClasses);
        noClasses()
                .that().resideInAPackage("com.docintel.document.api..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.document.persistence..")
                .because("la API solo conoce el servicio y el puerto del núcleo")
                .check(productionClasses);
    }

    // Spec: document-persistence / Requirement: Arquitectura de la persistencia / Scenario: Reglas de arquitectura de la persistencia
    @Test
    void elPuertoYElServicioEstanEnElNucleoDeDocument() {
        assertThat(productionClasses.get("com.docintel.document.DocumentRepository").getPackageName())
                .isEqualTo("com.docintel.document");
        assertThat(productionClasses.get("com.docintel.document.DocumentService").getPackageName())
                .isEqualTo("com.docintel.document");
        assertThat(productionClasses.get("com.docintel.document.DocumentRepository").isInterface()).isTrue();
    }

    // Spec: document-review / Requirement: Independencia del módulo review / Scenario: Reglas de arquitectura de review
    @Test
    void reviewSoloConoceExtractionYValidation() {
        noClasses()
                .that().resideInAPackage("com.docintel.review..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..",
                        "tools.jackson..", "com.fasterxml.jackson..", "com.anthropic..",
                        "com.docintel.processing..", "com.docintel.document..")
                .because("la revisión es lógica de negocio testeable sin Spring, y document es quien la usa")
                .check(productionClasses);
        noClasses()
                .that().resideInAnyPackage("com.docintel.processing..", "com.docintel.extraction..",
                        "com.docintel.validation..", "com.docintel.evaluation..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.review..")
                .because("solo document depende de review")
                .check(productionClasses);
    }
}
