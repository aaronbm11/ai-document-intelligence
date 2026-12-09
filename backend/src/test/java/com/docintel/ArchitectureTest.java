package com.docintel;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

    // Spec: extraction-schema / Requirement: Fábrica de extractores por modelo / Scenario: La fábrica no depende del proveedor
    @Test
    void laFabricaNoDependeDelProveedor() {
        List<String> names = List.of("com.docintel.extraction.DocumentExtractorFactory",
                "com.docintel.extraction.ExtractorSettings", "com.docintel.extraction.TokenPrice");
        for (String name : names) {
            assertThat(productionClasses.get(name).getPackageName()).isEqualTo("com.docintel.extraction");
        }
        noClasses()
                .that().haveFullyQualifiedName(names.get(0))
                .or().haveFullyQualifiedName(names.get(1))
                .or().haveFullyQualifiedName(names.get(2))
                .should().dependOnClassesThat().resideInAnyPackage("com.anthropic..", "com.docintel.extraction.adapter..")
                .because("la fábrica es un puerto: quien la usa no conoce el proveedor")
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
    void ningunModuloSalvoEvaluationDependeDeDocument() {
        noClasses()
                .that().resideInAnyPackage("com.docintel.processing..", "com.docintel.extraction..",
                        "com.docintel.validation..", "com.docintel.review..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.document..")
                .because("document es la capa superior que orquesta el flujo: solo evaluation usa su pipeline")
                .check(productionClasses);
    }

    /** Tipos del núcleo de document que evaluation puede usar (además, los records anidados de los marcados). */
    static final Set<String> PIPELINE_TYPES = Set.of("DocumentPipeline", "DocumentPipelineProperties",
            "PipelineResult", "PipelineStage", "PipelineOutcome", "DocumentStatus", "LlmUsage", "LlmCall",
            "ProgressListener", "ProcessingStep");
    private static final Set<String> PIPELINE_TYPES_WITH_NESTED = Set.of("PipelineResult", "ProcessingStep");

    private static boolean isAllowedPipelineType(JavaClass type) {
        if (!type.getPackageName().equals("com.docintel.document")) {
            return false;
        }
        String local = type.getName().substring("com.docintel.document.".length());
        int nested = local.indexOf('$');
        if (nested < 0) {
            return PIPELINE_TYPES.contains(local);
        }
        return PIPELINE_TYPES_WITH_NESTED.contains(local.substring(0, nested));
    }

    /** Regla de evaluation sobre document: dentro de document, solo los tipos del pipeline. */
    static ArchRule evaluationSoloUsaElPipelineDeDocument() {
        return noClasses()
                .that().resideInAPackage("com.docintel.evaluation..")
                .should().dependOnClassesThat(DescribedPredicate.describe(
                        "están en com.docintel.document.. y no son tipos del pipeline",
                        (JavaClass type) -> type.getPackageName().startsWith("com.docintel.document")
                                && !isAllowedPipelineType(type)))
                .because("evaluation reutiliza DocumentPipeline tal cual, sin la API, la persistencia ni la"
                        + " configuración de document");
    }

    // Spec: document-pipeline / Requirement: Independencia del módulo document / Scenario: Reglas de arquitectura de document
    // Spec: model-evaluation / Requirement: Independencia del módulo evaluation / Scenario: Reglas de arquitectura de evaluation
    @Test
    void evaluationSoloDependeDeLosTiposDelPipeline() {
        evaluationSoloUsaElPipelineDeDocument().check(productionClasses);
    }

    /** Fichero de clase de una clase de test (por ejemplo, una anidada de {@code ArchitectureSamples}). */
    private static Path classFile(Class<?> type) throws URISyntaxException {
        String simple = type.getName().substring(type.getPackageName().length() + 1);
        return Path.of(type.getResource(simple + ".class").toURI());
    }

    /**
     * Compila, en una carpeta temporal, una clase de prueba de {@code com.docintel.evaluation} que usa
     * {@code com.docintel.document.persistence.DocumentWriter}. Esa clase es privada de su paquete, así que no se puede
     * usar desde el código de test; se compila contra una copia pública vacía con el mismo nombre, que no se importa.
     */
    private static Path compileSampleUsingDocumentWriter(Path dir) throws IOException {
        Path sources = Files.createDirectories(dir.resolve("src"));
        Path writer = sources.resolve("DocumentWriter.java");
        Files.writeString(writer, "package com.docintel.document.persistence; public class DocumentWriter {}");
        Path sample = sources.resolve("UsesDocumentWriter.java");
        Files.writeString(sample, "package com.docintel.evaluation; public class UsesDocumentWriter {"
                + " com.docintel.document.persistence.DocumentWriter writer; }");
        Path classes = Files.createDirectories(dir.resolve("classes"));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-d", classes.toString(), writer.toString(), sample.toString());
        assertThat(status).isZero();
        return classes.resolve("com/docintel/evaluation/UsesDocumentWriter.class");
    }

    // Spec: document-pipeline / Requirement: Independencia del módulo document / Scenario: La evaluación usa el pipeline sin tocar la persistencia
    @Test
    void laEvaluacionUsaElPipelineSinTocarLaPersistencia(@TempDir Path dir) throws Exception {
        JavaClasses failing = new ClassFileImporter().importPaths(List.of(compileSampleUsingDocumentWriter(dir),
                classFile(samplesNamed("UsesDocumentService"))));
        assertThat(failing.contain("com.docintel.evaluation.UsesDocumentWriter")).isTrue();

        assertThatThrownBy(() -> evaluationSoloUsaElPipelineDeDocument().check(failing))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("com.docintel.evaluation.UsesDocumentWriter")
                .hasMessageContaining("com.docintel.document.persistence.DocumentWriter")
                .hasMessageContaining("UsesDocumentService")
                .hasMessageContaining("com.docintel.document.DocumentService");

        JavaClasses passing =
                new ClassFileImporter().importPaths(List.of(classFile(samplesNamed("UsesOnlyDocumentPipeline"))));
        assertThatCode(() -> evaluationSoloUsaElPipelineDeDocument().check(passing)).doesNotThrowAnyException();
    }

    /** Clase anidada de {@code com.docintel.evaluation.ArchitectureSamples}, que es privada de su paquete. */
    private static Class<?> samplesNamed(String simpleName) throws ClassNotFoundException {
        return Class.forName("com.docintel.evaluation.ArchitectureSamples$" + simpleName);
    }

    // Spec: model-evaluation / Requirement: Independencia del módulo evaluation / Scenario: Reglas de arquitectura de evaluation
    @Test
    void ningunModuloDependeDeEvaluation() {
        noClasses()
                .that().resideOutsideOfPackage("com.docintel.evaluation..")
                .should().dependOnClassesThat().resideInAPackage("com.docintel.evaluation..")
                .because("evaluation es una capa superior que orquesta: nadie depende de ella")
                .check(productionClasses);
    }

    // Spec: model-evaluation / Requirement: Independencia del módulo evaluation / Scenario: Reglas de arquitectura de evaluation
    @Test
    void evaluationNoConoceElProveedorNiLaRevision() {
        noClasses()
                .that().resideInAPackage("com.docintel.evaluation..")
                .should().dependOnClassesThat().resideInAnyPackage("com.anthropic..",
                        "com.docintel.extraction.adapter..", "com.docintel.review..")
                .because("la evaluación pide los extractores a la fábrica, sin ver el adaptador ni el SDK")
                .check(productionClasses);
        noClasses()
                .that().resideInAPackage("com.docintel.evaluation..")
                .should().dependOnClassesThat().resideInAnyPackage("com.docintel.processing.internal..",
                        "com.docintel.extraction.internal..", "com.docintel.validation.internal..",
                        "com.docintel.review.internal..")
                .because("un módulo no accede a las clases internas de otro")
                .check(productionClasses);
    }

    // Spec: model-evaluation / Requirement: Independencia del módulo evaluation / Scenario: Reglas de arquitectura de evaluation
    @Test
    void soloEvaluationAppUsaSpring() {
        noClasses()
                .that().resideInAPackage("com.docintel.evaluation..")
                .and().resideOutsideOfPackage("com.docintel.evaluation.app..")
                .should().dependOnClassesThat().resideInAPackage("org.springframework..")
                .because("la lógica de la evaluación se prueba sin Spring; evaluation.app solo conecta los beans")
                .check(productionClasses);
    }

    // Spec: document-pipeline / Requirement: Independencia del módulo document / Scenario: Reglas de arquitectura de document
    @Test
    void elNucleoDeDocumentNoDependeDeSpringJacksonNiDelSdk() {
        noClasses()
                .that().resideInAPackage("com.docintel.document")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..",
                        "tools.jackson..", "com.fasterxml.jackson..", "com.anthropic..", "com.docintel.evaluation..")
                .because("el pipeline es lógica de negocio testeable sin Spring y no conoce a quien lo evalúa")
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
