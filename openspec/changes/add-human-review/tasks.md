# Tareas: add-human-review

## Reglas comunes

- **Sin LLM real.** Ningún test llama a la API de Anthropic. Los tests usan los fakes de siempre y `FakeAnthropicApi`.
- **Maven.** Desde `backend/`, con `env -u ANTHROPIC_API_KEY ./mvnw verify`, y con Docker en marcha.
- **La demo del usuario no se toca.** No parar, modificar ni leer los contenedores `proyectollm-*`, su volumen ni `.env`.
- **Trazabilidad.** Cada test cita `// Spec: <capacidad> / Requirement: <nombre> / Scenario: <nombre>`; en el script de
  humo, con `# Spec:`.
- Los números de decisión remiten a `design.md`. Si no se indica otra cosa, los escenarios son de `document-review`.
- Cada tarea termina con todos los tests en verde.

## 1. Lógica de la revisión, sin Spring

- [ ] 1.1 Rutas corregidas en la validación (decisión 4):
  - `InvoiceValidator` y `DeliveryNoteValidator` ganan `validate(extracción, textos, rutasCorregidas)`; el de dos
    argumentos equivale a pasar un conjunto vacío. `QuoteSupportRule` se salta esas rutas.
  - Test nuevo en `QuoteSupportValidationTest`; los que ya existen no cambian.
  - Escenarios: `field-validation` / «Respaldo de cada campo con su cita» / «Campo corregido por una persona». Los otros
    ocho ya tienen test.
- [ ] 1.2 Tipos de `com.docintel.review` (decisión 1) y `review.internal.ExtractionEditor` (decisiones 4 y 5):
  - `ExtractionEditor` aplica `SET`, `ADD` y `REMOVE` sobre una extracción, sus rutas corregidas y sus incidencias, y
    devuelve los datos nuevos con los `AppliedChange`, o los errores.
  - Reglas de texto y formatos canónicos, con sus límites. Rutas comparadas por lista e índice, no por prefijo.
  - `AppliedChange.removedEntry` admite valores `null`.
  - Actualizar `review/package-info.java`.
  - `ExtractionEditorTest`, con tests unitarios propios de cada operación y formato. Los escenarios se prueban a través
    del servicio, en 1.3.
  - Regla nueva en `ArchitectureTest`.
  - Escenarios: «Independencia del módulo review» / «Reglas de arquitectura de review».
- [ ] 1.3 `ReviewService` (decisiones 2, 3, 6 y 10), con las comprobaciones en el orden 2 a 6 de la decisión 8:
  - En test, `InMemoryReviewRepository`, que comprueba la versión como el de verdad.
  - `ReviewServiceTest`, sin Spring, con las fixtures de `RawFixtures`, reloj fijo y `OutputCaptureExtension`.
  - Escenarios, todos los de estos requisitos:
    - «Estado tras una corrección» y «Acciones permitidas»;
    - «Datos originales y datos actuales» y «Corrección de un campo»;
    - «Cambios no válidos», «Formato de los valores corregidos», «Validación de los campos corregidos» y «Añadir y borrar
      entradas»;
    - «Aprobación», «Rechazo» y «Nombre y motivo»;
    - «Control de versiones», «Historial» y «Registro de la revisión sin datos».

## 2. Persistencia

- [ ] 2.1 Fichero de datos de V1, **antes de crear V2**:
  - `src/test/resources/db/v1-documents.sql`, con `INSERT` en `document`, `document_content` y `llm_call` de los cuatro
    documentos del escenario «Base de datos con documentos de V1».
  - Se genera una sola vez con el código actual y un PostgreSQL de Testcontainers, nunca con datos de la demo, y después
    queda fijo.
- [ ] 2.2 Migración `V2__add_document_review.sql` (decisión 7), sin tocar `V1`:
  - `DocumentEntity` gana `review_status` y `review_version`, y `save` fija el estado inicial.
  - Test `MigrationFromV1Test`, con contenedor propio: aplica V1 con `target("1")`, carga el fichero de 2.1, arranca la
    aplicación y comprueba los estados, las versiones y los `md5`. La parte HTTP del escenario se añade en 3.3.
  - Tests que cambian:
    - `SchemaMigrationTest`: 2 filas en el historial y la tabla `review_action`;
    - `JpaDocumentRepositoryTest`: las dos columnas nuevas en «Factura guardada» y «Documento ambiguo sin nombre»;
    - `MismatchedSchemaTest`: solo el comentario, porque ya aplica todas las migraciones.
  - Escenarios: `document-persistence` / «Esquema creado por Flyway» y «Datos del documento guardado» (todos).
- [ ] 2.3 `JpaReviewRepository` en `document.persistence` (decisiones 6 y 7):
  - `ReviewActionEntity`, el formato JSON de `changes` y el `UPDATE` condicionado a la versión.
  - Bean `ReviewService` en `DocumentConfiguration`. `DocumentConfigurationTest` añade un `ReviewRepository` en memoria.
  - Test `JpaReviewRepositoryTest`. El de las dos acciones simultáneas no usa esperas fijas: consulta `pg_stat_activity`
    hasta ver los dos bloqueos, con un límite de tiempo.
  - Escenarios: `document-persistence` / «Acciones de revisión guardadas» (los dos).
- [ ] 2.4 Lista y PDF en `DocumentRepository` y `DocumentService` (decisión 8):
  - `DocumentSummary`, con sus llamadas (etapa, proveedor y modelo), la página de resultados y las 3 consultas de la lista;
    lectura del contenido y del nombre.
  - `InMemoryDocumentRepository` implementa los métodos nuevos: guarda el contenido, ordena los ids como texto,
    registra cada documento guardado en un `InMemoryReviewRepository`, lee de él su estado de revisión y saca las llamadas
    de `LlmUsage`.
  - Tests nuevos en `JpaDocumentRepositoryTest`, con `RecordingStatementInspector` vaciado antes de cada página para contar
    sus sentencias.
  - Escenarios: `document-persistence` / «Llamadas al LLM en la lista» y «Lista y PDF sin leer el resultado» (todos).

## 3. API

- [ ] 3.1 Textos de los 7 `type` y de los 6 `review-error` en `messages.properties` y `messages_en.properties`
  (decisión 8):
  - Tests que cambian: `ProblemTexts` (7 `type` más y los textos de `review-error`) y `ProblemMessagesTest` (23 → 30,
    63 → 83, las claves nuevas y las plantillas sin `'`).
  - Escenarios: `document-api` / «Tablas de mensajes es y en» (todos).
- [ ] 3.2 Campo `review` en la respuesta:
  - `DocumentResponse` y `DocumentResponseMapper` lo añaden al final; `DocumentController` lo lee de `ReviewService`.
  - `PipelineFakes` crea el `ReviewService` de la API de prueba y `reset()` lo vacía.
  - Tests que cambian:
    - `DocumentControllerTest`: bean `ReviewService`; «Factura válida» compara sin `review`; «Mismo cuerpo salvo los
      mensajes» quita también los `message` de `review.validation.findings`;
    - `DocumentControllerTooLargeTest`: bean `ReviewService`;
    - `EndToEndWithFakeApiTest`: «Factura de principio a fin» compara sin `review`.
  - Escenarios:
    - «Estado inicial de la revisión» / «Estado inicial de cada resultado»;
    - `document-api` / «Revisión en la respuesta de un documento» / «Documento sin revisar» y «Documento sin
      extracción»;
    - `document-api` / «Endpoint de procesamiento de documentos», «Contenido que no se traduce», «Consulta de un documento
      guardado» y «Extremo a extremo con el servidor falso» (todos).
- [ ] 3.3 `ReviewController` con las tres rutas, y sus errores 404, 409, 415 y 422 en `DocumentApiExceptionHandler`
  (decisión 8):
  - DTO de entrada con `value` como `JsonNode`. El 415 elige `json-required` si la ruta admite JSON.
  - `ReviewControllerTest`, con `@WebMvcTest` de los dos controladores y `PipelineFakes`.
  - Ampliar `EndToEndWithFakeApiTest` y `MigrationFromV1Test`.
  - Escenarios:
    - `document-api` / «Revisión en la respuesta de un documento» / «Volver a subir un documento revisado»;
    - `document-api` / «Rutas de revisión» (todos);
    - `document-api` / «Errores de la revisión» / «Errores por campo en los dos idiomas», «Conflictos» y «Cuerpo que no es
      JSON y documento inexistente»;
    - `document-persistence` / «Migración de los documentos ya guardados» / «Base de datos con documentos de V1».
- [ ] 3.4 Forma estricta del cuerpo (decisión 8):
  - `spring-boot-starter-validation` en `pom.xml`, sin versión propia.
  - Interfaz `ReviewRequest`, conversor JSON estricto registrado en `ApiWebConfiguration`, anotaciones de Bean Validation
    en los DTO y `@Valid` en el controlador.
  - `handleHttpMessageNotReadable` y `handleMethodArgumentNotValid` dan 400 `invalid-json`.
  - Tests nuevos en `ReviewControllerTest`. Ningún test existente cambia.
  - Escenarios: `document-api` / «Forma del cuerpo de la revisión» (todos) y «Errores de la revisión» / «Prioridad entre
    errores».
- [ ] 3.5 `GET /api/documents` (decisión 8). Los parámetros se reciben como texto y se validan a mano:
  - Tests que cambian en `DocumentControllerTest`, porque `GET /api/documents` deja de dar 405: `metodoNoPermitido`,
    `ningunErrorSaleConElFormatoPorDefectoDeSpring` y `errores404405Y406EnIngles` usan `DELETE`, con `Allow` `GET` y
    `POST`; `laColeccionSigueSinGet` pasa a ser «Métodos de la colección».
  - Escenarios: `document-api` / «Lista de documentos», «Modelos de IA en la lista», «Errores como Problem Details»,
    «Problem Details en inglés» y «Métodos de las rutas de documentos» (todos). Este último sustituye a «Métodos de la ruta de un documento»: los
    comentarios `// Spec:` de sus otros dos tests cambian de requisito.
- [ ] 3.6 `GET /api/documents/{id}/content` y el saneado del nombre (decisión 9):
  - Test unitario del saneado y tests de la ruta con MockMvc.
  - Escenarios: `document-api` / «Descarga del PDF» y «Nombre saneado del PDF» (todos).

## 4. Prueba de humo

- [ ] 4.1 Puerto propio (decisión 11), sin tocar `compose.yaml`:
  - Crear `scripts/smoke/compose.smoke.yaml` y cambiar en `scripts/smoke-compose.sh` la función `compose`, `BASE_URL`, la
    comprobación del puerto libre, la del puerto publicado y el comentario inicial.
  - Se mantienen el proyecto `docintel-smoke`, la clave vacía y `--env-file` en todas las llamadas.
  - Test nuevo en `LocalDeploymentFilesTest`; los que ya existen no cambian.
  - Ejecutar el script con el puerto 8080 ocupado. Si la demo del usuario está en marcha, sirve tal cual; si no, ocuparlo
    con otro proceso, por ejemplo `python3 -m http.server 8080 --bind 127.0.0.1` en un directorio vacío.
  - Escenarios: `local-deployment` / «Puerto propio de la prueba de humo», «Red de la demo» y «Clave del LLM en tiempo de
    ejecución» (todos). Los de «Prueba de humo sin LLM real» no cambian y tienen que seguir pasando.
- [ ] 4.2 Ampliar `scripts/smoke-compose.sh`: lista de pendientes, descarga comparada con `cmp` y rechazo antes de recrear
  los contenedores, y comprobación del rechazo después.
  - Escenarios: `local-deployment` / «Revisión en la prueba de humo» / «Rechazo de un documento en blanco».

## 5. Documentación y cierre

- [ ] 5.1 Actualizar `README.md` y `document/package-info.java`. En el README:
  - un `curl` de la lista, del PDF y de cada acción;
  - el aviso de que nadie comprueba el nombre de quien revisa;
  - antes de actualizar una demo con datos, una copia con la demo en marcha:
    `docker compose exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' > ~/docintel-copia.sql`. Explicar
    que la imagen anterior no puede guardar documentos después de la migración y que la copia contiene facturas, así que
    no se sube al repositorio;
  - cómo restaurar esa copia en una base de datos vacía, probado con un proyecto de Compose aparte y nunca con la demo del
    usuario;
  - que la prueba de humo usa el puerto 18080 y se puede lanzar con la demo en marcha.
- [ ] 5.2 Ejecutar `env -u ANTHROPIC_API_KEY ./mvnw verify` y comprobar:
  - que termina en verde y que cada escenario de los cinco deltas tiene un test que lo cita;
  - que `V1__create_document_tables.sql` y `compose.yaml` no han cambiado;
  - que la única dependencia nueva de `pom.xml` es `spring-boot-starter-validation`;
  - que, en los tests que ya existían, `git diff main -- backend/src/test` solo contiene los cambios listados en las
    tareas 2.2, 2.3, 2.4, 3.1, 3.2, 3.3 y 3.5, además de métodos nuevos.
- [ ] 5.3 Anotar en `docs/bitacora.md` las decisiones del cambio. Lo hace la sesión principal.
- [ ] 5.4 Ejecutar `openspec validate add-human-review --strict` y comprobar que pasa.

## Al archivar (sesión principal)

Justo después de `openspec archive`, actualizar a mano el `Purpose` de `openspec/specs/local-deployment/spec.md`, porque un
delta no lo cambia. En «La prueba de humo», la línea ``- `docker compose -f compose.yaml -p docintel-smoke`;`` pasa a ser:

```markdown
  - `docker compose -f compose.yaml -f scripts/smoke/compose.smoke.yaml -p docintel-smoke`, donde el segundo fichero solo
    cambia el puerto publicado a `127.0.0.1:18080`, para no chocar con la demo del usuario;
```
