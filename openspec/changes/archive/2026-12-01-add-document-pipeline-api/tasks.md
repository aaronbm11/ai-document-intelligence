# Tareas: add-document-pipeline-api

Ningún test llama a la API real de Anthropic:

- Los adaptadores se prueban con `FakeAnthropicApi`.
- El pipeline y la API se prueban con `FakeDocumentClassifier`, `FakeDocumentExtractor` y `FakeOcrEngine`, sobre PDF
  generados con `TestPdfs`.
- La prueba real del clasificador (`ClaudeClassifierLiveSmokeTest`, etiqueta `llm`) se implementa, pero **no se
  ejecuta** sin confirmación explícita del usuario.

Cada test nuevo cita su requisito con
`// Spec: <capacidad> / Requirement: <nombre> / Scenario: <nombre>`. Los comandos de Maven se lanzan desde `backend/`
con `env -u ANTHROPIC_API_KEY`. Los números de decisión remiten a `design.md`.

## 1. Preparación

- [x] 1.1 Comprobar, sin cambiar código, y anotar los resultados en esta tarea:
  - Los artefactos del starter de Spring MVC y de su starter de test para Spring Boot 4.2.0, en el BOM de
    `spring-boot-dependencies` 4.2.0 o en Maven Central. Se esperan `spring-boot-starter-webmvc` y
    `spring-boot-starter-webmvc-test`; anotar si `spring-boot-starter-web` está obsoleto.
  - El paquete de `@WebMvcTest`, `@AutoConfigureMockMvc` y `MockMvcTester` en 4.2.
  - Que `ProblemDetail` se serializa con Jackson 3 aplanando las extensiones de `properties` (`code`, `stage`,
    `reason`, `retryable`).
  - Que un bean `MultipartConfigElement` propio hace que la autoconfiguración de multipart no cree el suyo.
  - En la documentación oficial de la API, que `claude-haiku-5-5` admite `output_config.format` `json_schema` y
    `output_config.effort` `low` sin `thinking`.

  Si falta el starter, o Haiku 5.5 no admite structured outputs o `effort`, **parar y preguntar al usuario**: cambia
  la decisión 5 o la 13.

  **Resultados (verificado):**
  - El BOM `spring-boot-dependencies` 4.2.0 y Maven Central (`<release>4.2.0</release>`) tienen
    `spring-boot-starter-webmvc` y `spring-boot-starter-webmvc-test` 4.2.0. `spring-boot-starter-web` 4.2.0 existe, pero
    su POM dice «deprecated in favor of spring-boot-starter-webmvc». `spring-boot-starter-webmvc-test` trae
    `spring-boot-starter-test`, `spring-boot-webmvc-test` y `spring-boot-starter-jackson-test`.
  - Paquetes en 4.2: `@WebMvcTest` y `@AutoConfigureMockMvc` en `org.springframework.boot.webmvc.test.autoconfigure`
    (jar `spring-boot-webmvc-test`); `MockMvcTester` en `org.springframework.test.web.servlet.assertj` (spring-test
    7.1.0); `OutputCaptureExtension` sigue en `org.springframework.boot.test.system`.
  - `ProblemDetail` con Jackson 3: spring-web 7.1.0 trae `ProblemDetailJacksonMixin` (`@JsonAnyGetter` sobre
    `properties`, con las anotaciones `com.fasterxml.jackson.annotation` que Jackson 3 sigue usando). Comprobado con
    los tests de la API: `code`, `stage`, `reason` y `retryable` salen en el primer nivel del JSON.
  - `MultipartAutoConfiguration` (ahora en `org.springframework.boot.servlet.autoconfigure`, jar `spring-boot-servlet`)
    declara su `MultipartConfigElement` con `@ConditionalOnMissingBean`. Comprobado en `MultipartLimitsTest`: con el
    bean propio solo hay un `MultipartConfigElement` en el contexto.
  - Documentación de la API (skill claude-api, `shared/models.md` y `shared/tool-use-concepts.md`): Claude Haiku 5.5
    (`claude-haiku-5-5`) está entre los modelos con structured outputs (JSON outputs con `output_config.format`) y admite
    `effort` de `low` a `max` (por defecto `medium`). El pensamiento es adaptativo y activo por defecto si no se envía
    `thinking`, lo que ya cubre el margen de `max_tokens` 2048 de la decisión 5. No hay punto de parada.
- [x] 1.2 En `backend/pom.xml`, añadir el starter de Spring MVC y su starter de test (`test`) verificados en la 1.1,
  sin versión (las gestiona el parent). Revisar `./mvnw dependency:tree` y anotar si aparecen conflictos.
  - Comprobar que `./mvnw -B verify` sigue en verde con los tests actuales, incluidos `BackendApplicationTests`
    (contexto con entorno web simulado) y `ArchitectureTest`.

  **Resultado:** `dependency:tree` sin conflictos; añade Tomcat 11.0.27, spring-web/spring-webmvc 7.1.0 y
  `spring-boot-starter-jackson` (Jackson 3.1.8). `./mvnw -B clean verify` en verde con los 539 tests existentes.

## 2. Contrato del clasificador (`com.docintel.extraction`)

- [x] 2.1 Crear la interfaz `DocumentClassifier` y el record `ClassifierOutput` (decisión 2).
  - `DocumentClassifier` tiene `classify(Map<Integer, String>)` y el método estático `checkRequest`.
  - `ClassifierOutput` exige una clasificación no nula y unos metadatos `Optional` no nulos.
  - El Javadoc documenta que los fallos son `ExtractionFailedException`.
  - Crear en test el `FakeDocumentClassifier` público. Puede devolver una clasificación con metadatos opcionales,
    lanzar una `ExtractionFailedException` dada o lanzar una `RuntimeException` dada, y en todos los casos registra
    las invocaciones con su texto por página.
  - Añadir a `FakeDocumentExtractor` un modo que adjunta unos `ExtractionMetadata` dados al resultado, y otro que
    lanza la `ExtractionFailedException` dada con sus metadatos. Los tests actuales del extractor falso siguen
    pasando sin cambios.
  - Tests de «Contrato del clasificador de documentos» (`document-classification`): «Clasificación con el
    clasificador falso», «Metadatos de la clasificación», «Texto por página vacío rechazado», «Salida sin
    clasificación rechazada» y «Fallo del clasificador».

## 3. Piezas del adaptador de clasificación sin SDK (`com.docintel.extraction.adapter.claude`)

- [x] 3.1 Crear `backend/src/main/resources/schemas/classification.schema.json` (decisión 3).
  - Generalizar la derivación de `ClaudeOutputSchema` para que también derive el esquema de clasificación (quitando
    `$schema` y `title`).
  - Los tests actuales de «Esquema de salida para la API» siguen pasando sin cambiar sus aserciones.
  - Tests de «Esquema de clasificación» (`claude-classification`): «Palabras clave admitidas» y «Tipos alineados con
    el catálogo».
- [x] 3.2 Escribir `backend/src/main/resources/prompts/classification/v1.md` con las frases obligatorias literales,
  los nombres `candidates` y `reason` y la descripción de los tres tipos (decisión 4).
  - Ampliar `PromptCatalog` con la carga de `prompts/classification/<versión>.md` y la versión registrada
    `classification/<versión>`. Un fichero inexistente da `IllegalArgumentException` con la ruta.
  - Tests de «Prompt de clasificación versionado»: «Frases obligatorias de clasificación», más un test unitario de
    `PromptCatalog` con una versión inexistente. El escenario «Versión de prompt de clasificación inexistente», que
    construye el clasificador, va en la 4.1.
- [x] 3.3 Cambiar `CostEstimator` para que reciba los precios y el modelo (decisión 4).
  - `ClaudeDocumentExtractor` le pasa su modelo configurado.
  - Los tests actuales de «Coste estimado» siguen pasando sin cambiar sus aserciones.
  - Añadir un test unitario: con el modelo `claude-haiku-5-5`, 1 000 tokens de entrada y 50 de salida, el coste es
    `0.000125`.
- [x] 3.4 Crear el record puro `ClaudeClassificationProperties` (`model`, `maxTokens`, `effort` con el enum
  `ClaudeProperties.Effort` y `promptVersion`) con `defaults()` y los mismos límites que `ClaudeProperties`
  (decisión 5).
  - Tests de «Configuración de la clasificación»: «Valores por defecto sin Spring» y «Valores de clasificación no
    válidos», parametrizado con todos los valores.

## 4. Adaptador `ClaudeDocumentClassifier`

- [x] 4.1 Implementar `ClaudeDocumentClassifier`, `implements DocumentClassifier, AutoCloseable` (decisión 4).
  - Constructor público `(ClaudeProperties, ClaudeClassificationProperties)` y constructor de paquete que además
    recibe `LongSupplier nanoTime` y `ClientFactory`.
  - Cliente creado con `ClaudeDocumentExtractor.createClient`.
  - Orden: `checkRequest` primero; después, sin clave, `NOT_CONFIGURED` sin crear el cliente.
  - Petición con modelo, `max_tokens` y `effort` de clasificación, esquema derivado de la 3.1, `system` de la 3.2 y
    mensaje de `DocumentRenderer`.
  - Interpretación con las reglas de la extracción, más las comprobaciones propias de la clasificación (lista
    vacía, duplicados y `reason` en blanco → `INVALID_RESPONSE` con metadatos, sin copiar el `reason`).
  - Traducción de errores con `ClaudeErrorMapper`.
  - Metadatos con `CostEstimator` y el modelo de clasificación.
  - Log INFO sin el `reason`.
  - Se permite sacar a una clase de paquete el código común con el extractor. Todos los tests actuales de
    `claude-extraction` siguen pasando sin cambiar sus aserciones.
  - Añadir a `ClaudeResponses` (test) `classification()`, que devuelve el `MessageBuilder` de «la respuesta correcta
    de clasificación» (`model` `claude-haiku-5-5`, `usage` 1 000/50), y `classification(String text)`, con otro
    texto. Lo usan los tests de esta tarea y el de extremo a extremo (10.1).
  - Tests con `FakeAnthropicApi`:
    - «Adaptador de Claude para el clasificador» (los 4).
    - «Petición de clasificación» (los 3).
    - «Prompt de clasificación versionado»: «Versión de prompt de clasificación inexistente».
    - «Interpretación de la respuesta de clasificación» (los 8).
    - «Errores HTTP y de red de la clasificación» (los 3).
    - «Metadatos y coste de la clasificación» (los 3).
    - «Clasificación sin clave y sin datos en el log» (los 3, con `OutputCaptureExtension` donde capturan la salida).

## 5. Configuración de Spring del clasificador

- [x] 5.1 Crear en `com.docintel.extraction.adapter.claude.config` el record
  `ClaudeClassificationConfigurationProperties` (`@ConfigurationProperties("docintel.extraction.claude.classification")`,
  `@DefaultValue`), con `toProperties()`.
  - En `ClaudeConfiguration`, añadir los beans `ClaudeClassificationProperties` y `DocumentClassifier`
    (`ClaudeDocumentClassifier`, que se cierra al parar el contexto y se registra también sin clave).
  - Tests con `ApplicationContextRunner` de «Configuración de la clasificación»: «Valores por defecto de la
    clasificación», «Configuración compartida» y «Valor de clasificación no válido con Spring».
  - Los tests actuales de «Configuración del adaptador» siguen pasando.

## 6. Modelo del pipeline (`com.docintel.document`, sin Spring)

- [x] 6.1 Crear los tipos de la decisión 7:
  - los enums `PipelineStage`, `PipelineOutcome` y `DocumentStatus`;
  - los records `LlmCall` y `LlmUsage`, con sus totales (coste `null` si alguna llamada no tiene coste, `0` sin
    llamadas);
  - el sellado `PipelineResult` (`Rejected`, `Failed`, `Completed`), con las invariantes de `Completed` en el
    constructor.

  Tests de «Invariantes del resultado completado»: «Combinaciones no válidas». Añadir tests unitarios de los totales
  de `LlmUsage` con los datos de «Clasificación y extracción sumadas» y de «Una llamada sin precio».
- [x] 6.2 Crear el record `DocumentPipelineProperties` (`excerptMaxPages`, `excerptMaxCharsPerPage`, `defaults()` y
  límites) y la función pura que construye el extracto a partir de un `ProcessedDocument` (decisión 6).
  - Tests de «Configuración del extracto»: «Límites del extracto».
  - Tests de «Extracto para la clasificación»: «Página larga recortada», «Corte sin partir un par sustituto» y
    «Página exactamente en el límite».

## 7. Servicio `DocumentPipeline`

- [x] 7.1 Implementar `DocumentPipeline` en `com.docintel.document` (decisiones 6, 7 y 12).
  - Constructor `(PdfTextExtractor, DocumentClassifier, DocumentExtractor, DocumentPipelineProperties)`.
  - Usa internamente `ExtractionService`, `InvoiceValidator` y `DeliveryNoteValidator`.
  - Método `process(byte[], String)`.
  - Captura solo `ExtractionFailedException`.
  - Una línea de log por documento, sin datos del documento.

  Tests sin Spring con `PdfTextExtractor` real, `FakeOcrEngine`, `TestPdfs` y los fakes de la 2.1:
  - «Flujo completo de un documento» (los 4).
  - «PDF rechazado sin llamar al LLM» (los 2).
  - «Documento sin texto sin llamar al LLM» («Dos páginas en blanco»).
  - «Extracto para la clasificación» («Primera página vacía»).
  - «Documentos no soportados y ambiguos» (los 2).
  - «Fallos del LLM en el pipeline» (los 5).
  - «Metadatos acumulados» (los 3).
  - «Registro del pipeline sin datos del documento» (los 3, con `OutputCaptureExtension`).

## 8. Configuración de Spring del pipeline

- [x] 8.1 Crear en `com.docintel.document.config` el record `DocumentConfigurationProperties`
  (`@ConfigurationProperties("docintel.document")`, con `classification-excerpt.max-pages` y `.max-chars-per-page`)
  y `DocumentConfiguration`, con los beans `DocumentPipelineProperties` y `DocumentPipeline`.
  - Tests con `ApplicationContextRunner` (o `@SpringBootTest` sin clave) de «Configuración del extracto»: «Valores
    por defecto del extracto» y «Valor del extracto no válido con Spring».

## 9. API REST (`com.docintel.document.api`)

- [x] 9.1 Crear los DTOs de respuesta como `record` y el mapeo explícito `DocumentResponseMapper` (decisión 8), así
  como el controlador `POST /api/documents` (`consumes` `multipart/form-data`, parte `file`), que pasa los bytes y
  `getOriginalFilename()` al pipeline y responde 200 con `Completed`.
  - Escribir `backend/src/test/resources/document-api/invoice-f-2026-001.response.json` con el JSON completo de la
    decisión 8.
  - El contexto de `@WebMvcTest` se reutiliza entre tests: crear un soporte de test que recrea el
    `FakeDocumentClassifier`, el `FakeDocumentExtractor` y el `FakeOcrEngine` en cada `@BeforeEach` (fakes nuevos o
    reiniciados en cada test), del que el `DocumentPipeline` de la `@TestConfiguration` los toma en cada petición.
  - Tests `@WebMvcTest`, con una `@TestConfiguration` que monta el `DocumentPipeline` real con esos fakes:
    - «Endpoint de procesamiento de documentos» («Factura válida»).
    - «Contrato JSON de la respuesta» (los 5).
    - «Estados de negocio con 200» (los 3).
- [x] 9.2 Crear el `@RestControllerAdvice`, que extiende `ResponseEntityExceptionHandler` (decisión 9).
  - El controlador traduce `Rejected` y `Failed` a excepciones propias de `document.api`, que el advice convierte en
    Problem Details con su `type`, `title`, `detail`, extensiones y `Retry-After`. El mensaje de `Rejected` y el de
    la `ExtractionFailedException` nunca van a la respuesta.
  - Crear `backend/src/main/resources/messages.properties` (UTF-8) con las claves `problem.<slug>.title` y
    `problem.<slug>.detail` de la tabla de textos de la decisión 9, y resolverlas en el advice con
    `messageSource.getMessage(clave, null, locale)`, sin argumentos (así `MessageFormat` no altera las comillas
    simples de `'file'`), en `Locale` español fijo, también en los métodos heredados de
    `ResponseEntityExceptionHandler` que se sobrescriben, con `spring.messages.fallback-to-system-locale=false` en `application.properties`. No hay
    cadenas de `title`/`detail` en el código. Añadir un test unitario que comprueba que cada clave de la tabla existe
    en `messages.properties` y no está en blanco.
  - Las excepciones de Spring MVC usan los `type` de la decisión 9: falta la parte → 400; `MultipartException` que no
    sea `MaxUploadSizeExceededException` → 400 `invalid-request` (manejador explícito); `Content-Type` no admitido →
    415; `MaxUploadSizeExceededException` → 413.
  - Cualquier otra excepción da el 500 genérico, con un log ERROR que solo lleva el nombre de la clase.
  - Igual que en la 9.1, cada test usa fakes nuevos o reiniciados.
  - Tests `@WebMvcTest` (MockMvc solo para estos; el multipart mal formado va en la 9.3):
    - «Errores como Problem Details»: «Falta la parte file» y «Petición que no es multipart».
    - «Fichero demasiado grande» («Rechazo TOO_LARGE del procesado»).
    - «Fichero no procesable» (los 2).
    - «Fallos del proveedor de LLM» (los 3).
    - «Error interno genérico» («Excepción inesperada en el pipeline», con `OutputCaptureExtension`).
- [x] 9.3 Crear en `document.api` la configuración que declara el bean `MultipartConfigElement`, calculado a partir
  de `ProcessingProperties` (decisión 10). Añadir `server.address=127.0.0.1` a `application.properties`
  (decisión 11).
  - Tests:
    - «Fichero demasiado grande»: «Límites por defecto alineados» (contexto de Spring).
    - Con `@SpringBootTest(webEnvironment = RANDOM_PORT)`, `docintel.processing.max-file-size=1KB` y el `HttpClient`
      del JDK contra `http://127.0.0.1:<local.server.port>/api/documents` (no `localhost`): «Fichero demasiado
      grande» («Un byte por encima del límite en el servidor real» y «Exactamente el límite en el servidor real») y
      «Errores como Problem Details» («Multipart mal formado en el servidor real»).
    - «Demo local protegida»: «Solo en local».
- [x] 9.4 En la configuración de la 9.3, fijar `fileSizeThreshold` del `MultipartConfigElement` igual a `maxFileSize`
  (decisión 10, confirmada por el usuario), para que el PDF subido se quede en memoria y no se escriba en un
  temporal. Test con el contexto de Spring que cita «Fichero demasiado grande»: con la configuración por defecto,
  `fileSizeThreshold` es 10 485 760, igual a `maxFileSize`; y con `docintel.processing.max-file-size=1KB`, los dos
  son 1 024. Los tests de la 9.3 siguen pasando.

## 10. Extremo a extremo

- [x] 10.1 Hacer públicos, en test y sin cambiar su comportamiento, estos miembros (los tests actuales siguen
  pasando):
  - `FakeAnthropicApi`: la clase, su constructor, `baseUrl()`, `enqueue(FakeResponse...)`, `requests()`,
    `requestCount()`, `onlyRequest()` y `close()`.
  - `FakeAnthropicApi.FakeResponse`: el record (con sus componentes `status`, `headers`, `body` y `delay`),
    `json(int, String)` y `withDelay(Duration)`.
  - `FakeAnthropicApi.RecordedRequest`: el record (con sus componentes `method`, `path`, `headers` y `body`),
    `json()` y `header(String)`.
  - `ClaudeResponses`: la clase, las constantes `MODEL`, `INPUT_TOKENS` y `OUTPUT_TOKENS`, y `message()`,
    `invoice()`, `invoice(JsonNode)`, `deliveryNote()`, `deliveryNote(JsonNode)`, `classification()`,
    `classification(String)` (creados en la 4.1), `messageWithThinking()`, `error(int, String, String)`,
    `html(int, String)`, `texts(JsonNode)` y `resource(String)`.
  - `ClaudeResponses.MessageBuilder`: la clase, `model(String)`, `stopReason(String)`, `refusalCategory(String)`,
    `text(String)`, `text(JsonNode)`, `thinking(String)`, `redactedThinking(String)`, `usage(long, long)`, `json()` y
    `response()`.
  - Tests `@SpringBootTest` + `@AutoConfigureMockMvc`, con `@DynamicPropertySource` apuntando al servidor falso:
    - «Extremo a extremo con el servidor falso»: «Factura de principio a fin», con `OutputCaptureExtension`.
    - «Demo local protegida»: «Sin clave no se llama al proveedor», con `docintel.extraction.claude.api-key=`
      (vacía) fijada en el test.

## 11. Arquitectura

- [x] 11.1 Añadir a `ArchitectureTest` las cuatro reglas de la decisión 1. Tests de «Independencia del módulo
  document»: «Reglas de arquitectura de document».
  - Actualizar el Javadoc de `document/package-info.java` (pipeline en la raíz, `api` y `config`) y el de
    `extraction/package-info.java` (clasificador y su adaptador).

## 12. Prueba real y verificación

- [x] 12.1 Crear `ClaudeClassifierLiveSmokeTest`, con `@Tag("llm")`, según «Prueba real del clasificador con
  confirmación del usuario». Empieza abortando con `TestAbortedException` si `ANTHROPIC_API_KEY` no está definida.
  - Verificar «Perfil llm sin clave» (`claude-extraction`, modificado) con
    `env -u ANTHROPIC_API_KEY ./mvnw -B -Pllm -Dgroups=llm test`: sin clave no cuesta nada.
  - **No ejecutarlo con clave** en esta tarea. El escenario «Prueba real con confirmación del usuario» de
    `claude-extraction` no cambia de comportamiento y sigue cubierto por `ClaudeLiveSmokeTest`.
- [x] 12.2 Comprobar la trazabilidad: cada `#### Scenario` de los cinco deltas tiene al menos un test que cita su
  requisito (`grep -r "Spec: claude-classification\|Spec: document-pipeline\|Spec: document-api" backend/src/test` y
  `"Requirement: Contrato del clasificador de documentos"`).
  - Ejecutar `env -u ANTHROPIC_API_KEY ./mvnw -o -B verify`: debe quedar en verde y sin las dos pruebas reales en
    `target/surefire-reports` («Build por defecto sin la prueba real»).
  - Ejecutar `env -u ANTHROPIC_API_KEY ./mvnw -o -B -Pocr verify` con Tesseract instalado: debe quedar en verde y sin
    las dos pruebas reales («Perfil de OCR sin la prueba real»).

## Workflow follow-up

- Revisión de la spec por `spec-reviewer` y aprobación humana antes de implementar.
- Tras implementar, revisión por `code-reviewer`, verificación por `qa-evaluator` y aprobación humana. Las pruebas
  reales (`-Pllm` con clave) solo se ejecutan si el usuario lo confirma explícitamente.
- Después: `openspec archive add-document-pipeline-api`.
