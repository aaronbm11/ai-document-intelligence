# Tareas: add-processing-progress

## Reglas comunes

- **Sin LLM real.** Ningún test llama a la API de Anthropic.
- **Maven.** Desde `backend/`, con `env -u ANTHROPIC_API_KEY ./mvnw verify`, y con Docker en marcha.
- **La demo del usuario no se toca.** No parar, modificar ni leer los contenedores `proyectollm-*`, su volumen, el puerto
  8080 ni `.env`.
- **Trazabilidad.** Cada test cita `// Spec: <capacidad> / Requirement: <nombre> / Scenario: <nombre>`; en el script de
  humo, con `# Spec:`.
- Los números de decisión remiten a `design.md`. Si no se indica otra cosa, los escenarios son de `processing-progress`.
- Cada tarea termina con todos los tests en verde.
- **Tests existentes.** Solo cambian los dos del texto del 406 (tarea 2.1). Los demás ficheros que nombra cada tarea solo se
  amplían.

## 1. Avisos, sin Spring

- [ ] 1.1 `LlmModel` y `model()` en los dos puertos y en los adaptadores de Claude (decisión 2):
  - `FakeDocumentClassifier` y `FakeDocumentExtractor` devuelven el proveedor y el modelo de sus metadatos, o vacío.
  - Tests en `ClaudeConfigurationTest` y `ClaudeClassificationConfigurationTest`, y un `LlmModelTest` nuevo.
  - Escenarios: «Modelo que va a trabajar» (los dos).
- [ ] 1.2 `OcrListener` y `PdfTextExtractor.process(byte[], String, OcrListener)` (decisión 2):
  - Los métodos actuales equivalen a pasar uno que no hace nada.
  - Test nuevo en `OcrProcessingTest`.
  - Escenarios: «Aviso de cada página con OCR» / «Página demasiado grande para el OCR».
- [ ] 1.3 `ProcessingStep`, `ProgressListener` y las versiones con avisos de `DocumentPipeline.process` y
  `DocumentService.submit` (decisión 2):
  - Tests nuevos en `DocumentPipelineTest` y `DocumentServiceTest`.
  - Escenarios:
    - «Avisos de los pasos del procesado» (todos);
    - «Aviso de cada página con OCR» / «Una página escaneada entre páginas nativas» y «Páginas en blanco sin LLM»;
    - «Fallo de quien escucha» / «Excepción en el primer aviso».

## 2. API

- [ ] 2.1 Texto neutro del 406 (decisión 1):
  - `problem.not-acceptable.detail` en `messages.properties` y `messages_en.properties`.
  - Tests que cambian: `ProblemTexts` (es y en) y, en `DocumentControllerTest`, los de «Formato de respuesta no admitido sin
    llamar al LLM» y «404, 405 y 406 en inglés», que repiten el texto. `ProblemMessagesTest` no cambia: lee `ProblemTexts`.
  - Escenarios: `document-api` / «Errores como Problem Details», «Problem Details en inglés» y «Tablas de mensajes es y en»
    (todos). Ya tienen test.
- [ ] 2.2 Flujo de eventos en `DocumentController` (decisiones 1, 3, 4 y 5):
  - Segundo método de `POST /api/documents`, con `produces = text/event-stream`. Lee los bytes, abre el flujo y llama al
    servicio en el mismo hilo.
  - `ProgressStream` escribe los eventos y se calla si el cliente se ha ido.
  - `DocumentApiExceptionHandler` gana el método que convierte una excepción en su Problem Details, compartido por las dos
    respuestas. El método JSON no cambia su comportamiento.
  - En test, `PipelineFakes` pasa de lambdas a clases que delegan también `model()`, e `InMemoryReviewRepository` puede
    fallar en el siguiente `find`; `clear()` lo desactiva.
  - `ProgressStreamTest` nuevo, con `@WebMvcTest` y `PipelineFakes`, y un lector de eventos de test que se reutiliza en
    2.3. Test nuevo en `RealServerMultipartTest` para el 413.
  - Escenarios:
    - «Formato del flujo de eventos», «Datos de cada paso», «Evento final con el documento», «Evento final con el
      error», «Errores antes de abrir el flujo» y «Avisos sin datos del documento» (todos);
    - «Un único evento final» / «Fallo después de guardar»;
    - `document-api` / «Endpoint de procesamiento de documentos» / «Factura válida», que ya tiene test;
    - `document-api` / «Elección entre JSON y flujo de eventos» (los dos).
- [ ] 2.3 Comportamiento con el servidor real (decisiones 3 y 5), en `RealServerProgressTest`:
  - `RANDOM_PORT`, Testcontainers y clasificador y extractor `@Primary` que delegan en los de cada test.
  - Las esperas usan `CountDownLatch` o `CyclicBarrier` con un máximo de 10 s, sin pausas fijas, salvo el clasificador que
    tarda 1 s.
  - Para la desconexión, un `Socket` con `setSoLinger(true, 0)`: al cerrarlo, la siguiente escritura del servidor falla
    seguro.
  - La parada usa su propio contexto, para no cerrar el que comparten los demás tests. **No importa
    `PostgresTestcontainer`:** al cerrarse pararía el contenedor de toda la suite. Recibe la URL, el usuario y la contraseña
    como propiedades `spring.datasource.*`, y el test vacía las tablas antes y después.
  - Corregir en `ProgressStream` o en el controlador lo que estos tests descubran.
  - Escenarios: «Un único evento final» / «Error de Java durante la clasificación», y «Eventos en directo»,
    «Cliente que se desconecta», «Flujos simultáneos» y «Parada con un procesado en curso» (todos).

## 3. Prueba de humo, documentación y cierre

- [ ] 3.1 Ampliar `scripts/smoke-compose.sh` con los dos flujos, después de subir `blanco.pdf` y **antes de recrear los
  contenedores**: `factura.pdf` solo se envía al contenedor donde se ha comprobado que la clave está vacía. Ejecutarlo.
  - Escenarios: `local-deployment` / «Flujo de eventos en la prueba de humo» / «Flujo sin clave y flujo de un duplicado».
- [ ] 3.2 Documentación:
  - `README.md`: un `curl -N` con `Accept: text/event-stream`, la tabla de eventos y qué pasa si se corta la conexión.
  - `document/package-info.java` y el Javadoc de `DocumentController`.
- [ ] 3.3 Verificación final: `env -u ANTHROPIC_API_KEY ./mvnw verify`, `scripts/smoke-compose.sh` y
  `openspec validate add-processing-progress --strict`.
