# Tareas: add-persistence-docker

## Reglas comunes

- **Docker.** Antes de empezar, el daemon de Docker tiene que estar arrancado. A partir de la tarea 1.1,
  `./mvnw verify` usa Testcontainers (decisión 9 del diseño).
- **Sin LLM real.** Ningún test llama a la API real de Anthropic:
  - el servicio y la API usan los fakes de siempre (`FakeDocumentClassifier`, `FakeDocumentExtractor`,
    `FakeOcrEngine` y `PipelineFakes`);
  - el extremo a extremo usa `FakeAnthropicApi`;
  - la prueba de humo fuerza la clave vacía.
  No hace falta prueba real: no cambian ni los prompts ni las llamadas al LLM.
- **Trazabilidad.** Cada test nuevo cita su requisito:
  - en Java, con `// Spec: <capacidad> / Requirement: <nombre> / Scenario: <nombre>`;
  - en `scripts/smoke-compose.sh`, con `# Spec: …`.
- **Maven.** Los comandos se lanzan desde `backend/` con `env -u ANTHROPIC_API_KEY`.
- Los números de decisión remiten a `design.md`.

## 1. Base de datos y esquema

- [x] 1.1 Añadir PostgreSQL, Flyway y JPA, con la migración inicial (decisiones 1, 9 y 10):
  - **`pom.xml`:**
    - `spring-boot-starter-data-jpa`, `spring-boot-starter-flyway`, `org.flywaydb:flyway-database-postgresql` y
      `org.postgresql:postgresql` (runtime);
    - en test, `spring-boot-testcontainers` y los módulos de Testcontainers para JUnit 5 y PostgreSQL;
    - todas con las versiones del BOM de Spring Boot.
  - **`application.properties`:**
    - `spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/docintel`, sin usuario ni contraseña;
    - `spring.jpa.hibernate.ddl-auto=validate`;
    - `spring.jpa.open-in-view=false`;
    - `server.address=127.0.0.1` no cambia.
  - **Migración** `src/main/resources/db/migration/V1__create_document_tables.sql`, con las tablas, restricciones y
    claves de la decisión 1.
  - **Soporte de test `PostgresTestcontainer`:**
    - un único contenedor estático con `@ServiceConnection`;
    - la constante pública `IMAGE`, con una etiqueta `postgres:17.<menor>-alpine` que exista.
  - Que todos los tests `@SpringBootTest` actuales lo importen: `BackendApplicationTests`, `EndToEndWithFakeApiTest`,
    `NoApiKeyTest`, `RealServerMultipartTest` y los demás que aparezcan al buscar `@SpringBootTest`.
  - Test `SchemaMigrationTest`, con contexto completo y el contenedor compartido.
  - Escenarios: `document-persistence` / «Esquema creado por Flyway» / «Migración sobre una base vacía» y
    «Configuración de JPA».
- [x] 1.2 Crear en test `PostgresTestcontainerConfiguration` y `TestBackendApplication` (decisión 12):
  - la aplicación se lanza con `./mvnw spring-boot:test-run` contra el contenedor de `PostgresTestcontainer`;
  - sin escenario propio: es una herramienta de desarrollo;
  - comprobar a mano que arranca y que `POST /api/documents` con un fichero que no es PDF responde 422.

## 2. Núcleo: tipos, puerto y servicio (sin Spring)

- [x] 2.1 Crear en `com.docintel.document` los tipos y el puerto de la decisión 4:
  - `StoredDocument`, `NewDocument` (con su validación y la copia del contenido), `DuplicateDocumentException` y la
    interfaz `DocumentRepository`;
  - test unitario `NewDocumentTest`.
  - Escenarios: `document-persistence` / «Documento nuevo válido» / «Valores no válidos» y «Copia del contenido».
- [x] 2.2 Crear `DocumentService` y `SubmissionResult` (`Created`, `Duplicate`, `Rejected` y `Failed`) en
  `com.docintel.document` (decisiones 4 y 6):
  - Pasos de `submit` y log según la decisión 4.
  - Crear en test `InMemoryDocumentRepository`, que imita el puerto:
    - lanza `DuplicateDocumentException` si el hash ya está guardado;
    - tiene un modo para simular una carrera: primera búsqueda vacía y un documento ajeno insertado justo antes del
      primer `save`;
    - tiene un modo en el que `save` lanza siempre la excepción y la búsqueda nunca encuentra nada.
  - `DocumentServiceTest`, sin Spring, con el pipeline de `PipelineFixtures`, un reloj fijo, un generador de UUID de
    la lista del `Purpose` de la spec y `OutputCaptureExtension` para el log.
  - Escenarios: `document-persistence`:
    - «Subida de un documento nuevo» / «Primera subida de la factura» y «Dos documentos distintos».
    - «Duplicado sin reprocesar» / «Misma factura con otro nombre» y «Duplicado sin volver a pasar el OCR».
    - «Carrera entre dos subidas» / «Otra subida guarda primero» y «Duplicado que no aparece».
    - «Rechazos y fallos sin guardar» / «Fichero que no es PDF» y «Fallo del LLM y nuevo intento».
    - «Registro del servicio sin datos del documento» / «Log de una subida y su duplicado».

## 3. Adaptador JPA

- [x] 3.1 Crear el adaptador en `com.docintel.document.persistence` (decisiones 1, 2, 3 y 5):
  - **Entidades JPA** `DocumentEntity`, `DocumentContentEntity` y `LlmCallEntity`, más las interfaces de Spring Data.
  - **`ResultJsonCodec`** con sus records del formato v1:
    - usa un `JsonMapper` de Jackson 3 propio y estricto;
    - no depende de `document.api` ni de Jackson 2;
    - la versión 1 es la única que sabe leer.
  - **Entidades sin `merge`:** `Persistable<UUID>` con `isNew()` a `true` al crear, o `EntityManager.persist`
    directamente. `DocumentEntity` no tiene ninguna asociación con `DocumentContentEntity` ni con `LlmCallEntity`.
  - **Tipos de los campos** según el riesgo de `ddl-auto=validate`: `short` para las columnas `smallint` y el mapeo
    de `char(64)` elegido.
  - **`JpaDocumentRepository`** (`@Component`, sin `@Repository`), que implementa `DocumentRepository`:
    - `save` delega en `DocumentWriter.insert` (`@Transactional`, `persist` + `flush`);
    - al volver del proxy, busca en la cadena de causas `org.hibernate.exception.ConstraintViolationException` con
      `getConstraintName()` igual a `uk_document_sha256` y solo entonces lanza `DuplicateDocumentException`;
      cualquier otra excepción se relanza sin cambios;
    - las búsquedas usan transacciones de solo lectura;
    - los metadatos de la extracción se reconstruyen a partir de la llamada `EXTRACTION`;
    - un JSON con versión, propiedad desconocida o propiedad obligatoria ausente se convierte en
      `IllegalStateException`.
  - **`JpaDocumentRepositoryTest`**, con PostgreSQL de Testcontainers, Flyway y `JdbcTemplate` para las consultas
    SQL de los escenarios:
    - vacía las tablas en `@BeforeEach`;
    - los resultados se obtienen con el pipeline de `PipelineFixtures` y los fakes;
    - comprueba también que `pg_typeof(result)` es `jsonb`;
    - comprueba, con las `Statistics` de Hibernate o contando las sentencias SQL, que `findById` y `findBySha256` no
      consultan `document_content`.
  - **`MismatchedSchemaTest`**, con un contenedor propio para no romper el compartido: aplica V1, borra
    `llm_call.prompt_version` y comprueba que el contexto no arranca.
  - Escenarios: `document-persistence`:
    - «Esquema creado por Flyway» / «Esquema que no coincide con las entidades».
    - «Datos del documento guardado» / «Factura guardada» y «Documento ambiguo sin nombre».
    - «Formato del resultado guardado» / todos.
    - «Lectura sin pérdida» / todos.
    - «Llamadas al LLM guardadas» / todos.
    - «Un documento por SHA-256» / todos.

## 4. API

- [x] 4.1 Subir documentos a través de `DocumentService` (decisiones 4, 6, 7 y 9):
  - **Bean.** `DocumentConfiguration` crea `DocumentService` con `Clock.systemUTC()` y `UUID::randomUUID`.
  - **`DocumentConfigurationTest`:** el `ApplicationContextRunner` añade
    `withBean(DocumentRepository.class, InMemoryDocumentRepository::new)` y comprueba también
    `hasSingleBean(DocumentService.class)`.
  - **`DocumentController`** recibe `DocumentService`:
    - `Created` → 201 con `Location`;
    - `Duplicate` → 200 sin `Location`;
    - `Rejected` y `Failed`, igual que hoy.
  - **`DocumentResponse`** añade `id` como primer campo, y `DocumentResponseMapper.toResponse` recibe
    `StoredDocument`.
  - **`@WebMvcTest`.** Toda configuración de test que hoy crea el bean `DocumentPipeline` (en `DocumentControllerTest`
    y `DocumentControllerTooLargeTest`, entre otras) crea ahora `DocumentService` con:
    - el pipeline de `PipelineFakes`;
    - el `InMemoryDocumentRepository` de `PipelineFakes`;
    - un reloj fijo y un generador de UUID aleatorios.
    `PipelineFakes.reset()` vacía también el repositorio.
  - **Tests actuales que cambian.** Las aserciones de estado 200 de una primera subida correcta pasan a 201, y las
    comparaciones JSON estrictas con `invoice-f-2026-001.response.json` quitan antes la clave `id`. Esto afecta a
    `DocumentControllerTest` y `EndToEndWithFakeApiTest`.
  - **Tablas vacías.** Los tests de contexto completo que suben documentos correctos vacían las tablas en
    `@BeforeEach` (`TRUNCATE document CASCADE`).
  - **Comentarios.** Los comentarios `// Spec: document-api / Requirement: Estados de negocio con 200` pasan a
    `Estados de negocio sin error HTTP`.
  - El resto de aserciones actuales no cambia.
  - Escenarios: `document-api`:
    - «Endpoint de procesamiento de documentos» / «Factura válida».
    - «Estados de negocio sin error HTTP» / «Contrato no soportado», «Documento ambiguo» y «Documento sin texto».
    - «Cabeceras de idioma» / «Respuesta 201 en inglés» (el test actual de «Respuesta 200 en inglés», que pasa a
      201 y cambia de comentario), «Respuesta 200 en inglés» (test nuevo: segunda subida, un duplicado, en inglés),
      «Error sin cabecera» e «Idioma no admitido» (tests actuales, sin cambios).
    - «Mensajes de hallazgos y avisos en el idioma de la respuesta» / todos (tests actuales, sin cambios; en los que
      envían el mismo PDF dos veces, la segunda respuesta es un duplicado 200).
    - «Contenido que no se traduce» / «Mismo cuerpo salvo los mensajes» (test actual; su segunda subida pasa a ser
      un duplicado), «Motivo de un documento no soportado» (con 201) y «Extensiones de los errores sin traducir»
      (test actual, sin cambios).
    - «Subida de un documento ya guardado» / «La misma factura con otro nombre» y «Duplicado pedido en otro idioma».
- [x] 4.2 Añadir `GET /api/documents/{id}` y el `type` `document-not-found` (decisión 7):
  - **`@GetMapping("/{id}")`** con `produces = application/json` y la variable de ruta como `String`. Un id que no es
    un UUID, o un documento inexistente, lanza una excepción propia que el advice convierte en 404
    `document-not-found`.
  - **Mensajes.** Añadir `problem.document-not-found.title` y `.detail` a `messages.properties` y
    `messages_en.properties`, con los textos de la decisión 7, y actualizar el comentario de cabecera.
  - **`ProblemTexts`.** El `type` nuevo entra en las dos tablas.
  - **`ProblemMessagesTest`.** `hasSize(22)` pasa a 23, y el recuento de claves pasa a 2 × 23 + `FindingCode` +
    `WarningCode` (63 hoy).
  - Tests con MockMvc en los dos idiomas.
  - Escenarios: `document-api`:
    - «Consulta de un documento guardado» / «Consulta tras la subida» y «Consulta en otro idioma».
    - «Cabeceras de idioma» / «Consulta en inglés» (test nuevo con `GET`).
    - «Documento no encontrado» / «Id inexistente», «Id que no es un UUID» e «Id inexistente en inglés».
    - «Métodos de la ruta de un documento» / «Método no permitido en un documento», «Formato no admitido en la
      consulta» y «La colección sigue sin GET».
    - «Tablas de mensajes es y en» / todos (los tests actuales, con los recuentos nuevos).

## 5. Contexto completo con PostgreSQL

- [x] 5.1 Ampliar `EndToEndWithFakeApiTest` (decisiones 6 y 9):
  - tras la subida, comprobar con `JdbcTemplate` las filas de `document` y `llm_call`;
  - después, una segunda subida y un `GET`, comprobando que el servidor falso sigue con 2 peticiones.
  - Escenarios: `document-api` / «Extremo a extremo con el servidor falso» / «Factura de principio a fin» y «Segunda
    subida y consulta sin llamar al servidor falso».
- [x] 5.2 Comprobar en el contexto completo qué no se guarda y que no hay transacción durante el LLM (decisión 5):
  - **`NoApiKeyTest`:** vaciar las tablas en `@BeforeEach` y comprobar que tras el 503 `document` está vacía.
  - **`NoTransactionDuringLlmTest`:**
    - un `@TestConfiguration` con un `DocumentClassifier` `@Primary` que anota
      `TransactionSynchronizationManager.isActualTransactionActive()`;
    - comprueba que el valor anotado es `false` y que el documento queda guardado.
  - Escenarios: `document-persistence` / «Rechazos y fallos sin guardar» / «Sin clave no se guarda nada», y «Sin
    transacción durante el LLM» / «Clasificación fuera de transacción».

## 6. Arquitectura

- [x] 6.1 Añadir a `ArchitectureTest` las reglas de la persistencia y actualizar el Javadoc de
  `com.docintel.document.package-info` con `DocumentService`, el puerto y el paquete `document.persistence`:
  - `jakarta.persistence..`, `org.springframework.data..`, `org.springframework.dao..`,
    `org.springframework.transaction..` y `org.hibernate..` solo se usan en `document.persistence`;
  - `document.persistence` y `document.api` no dependen uno del otro;
  - `DocumentRepository` y `DocumentService` están en `com.docintel.document`.
  - Las reglas actuales siguen pasando sin cambios.
  - Escenario: `document-persistence` / «Arquitectura de la persistencia» / «Reglas de arquitectura de la
    persistencia».

## 7. Demo con Docker Compose

- [x] 7.1 Crear los ficheros de despliegue (decisión 10):
  - `backend/Dockerfile`, `backend/.dockerignore`, `compose.yaml` en la raíz y `.env.example`;
  - `.gitignore` ya ignora `.env` y deja pasar `.env.example`: comprobarlo, sin cambiarlo.
  - Test estático `LocalDeploymentFilesTest` en `backend/src/test/java/com/docintel/`:
    - lee los ficheros desde `..`;
    - interpreta `compose.yaml` con SnakeYAML, que ya está en el classpath de Spring Boot;
    - compara la imagen de postgres con `PostgresTestcontainer.IMAGE`;
    - comprueba que ningún servicio tiene `container_name`.
  - Comprobar a mano que `docker compose build` termina.
  - Escenarios: `local-deployment`:
    - «Servicio PostgreSQL» / «Definición del servicio postgres».
    - «Imagen del backend» / «Contenido del Dockerfile» y «Ficheros excluidos del contexto de construcción».
    - «Red de la demo» / «Puerto y dirección en los ficheros».
    - «Clave del LLM en tiempo de ejecución» / «Clave en compose.yaml».
    - «Orden de arranque y conexión a la base de datos» / «Dependencia y conexión en compose.yaml».
    - «Secretos fuera del repositorio y de la imagen» / «.env.example y .gitignore».
    - «Prueba de humo sin LLM real» / «Sin nombres de contenedor fijos».
- [x] 7.2 Crear `scripts/smoke/factura.pdf` y `scripts/smoke/blanco.pdf` y el test que los comprueba
  (decisión 11):
  - `factura.pdf` tiene las líneas de `fixtures/raw/invoice-f-2026-001.page1.txt`; `blanco.pdf` es 1 página en
    blanco.
  - Se generan una sola vez y solo se suben los PDF, no el código que los genera:
    - `factura.pdf` con `TestPdfs.nativeText(PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001))`, que es
      lo mismo que `PipelineFixtures.invoicePdf()`;
    - `blanco.pdf` con `TestPdfs.blank(1)`.
  - El test compara el texto extraído, no los bytes.
  - Test `SmokePdfsTest`, con `PdfTextExtractor` y un `FakeOcrEngine` que responde sin texto.
  - Escenario: `local-deployment` / «Prueba de humo sin LLM real» / «PDF de la prueba de humo».
- [x] 7.3 Crear `scripts/smoke-compose.sh` (bash, ejecutable) según la decisión 11:
  - todas las órdenes con `docker compose -f compose.yaml -p docintel-smoke --env-file "$TMP_ENV"`;
  - `$TMP_ENV`, creado con `mktemp`, con `POSTGRES_DB=docintel`, `POSTGRES_USER=docintel`, una `POSTGRES_PASSWORD`
    aleatoria y `ANTHROPIC_API_KEY=sk-ant-ficticia-0000`, mientras el shell exporta `ANTHROPIC_API_KEY=` vacía; el
    `.env` del usuario no se lee;
  - el escenario «Falta la contraseña de la base de datos» se lanza con
    `env -u POSTGRES_PASSWORD POSTGRES_DB=docintel POSTGRES_USER=docintel docker compose -f compose.yaml --env-file /dev/null config`;
  - `down -v` al empezar y en un `trap` de `EXIT`, `INT` y `TERM`, que borra también `$TMP_ENV`;
  - comprobación de la clave vacía dentro del contenedor antes de enviar ningún PDF;
  - código de salida distinto de 0 ante cualquier comprobación fallida;
  - un comentario `# Spec:` en cada comprobación.
  - Ejecutarlo dos veces con Docker en marcha y dejar las salidas en el informe de la tarea (no cuesta dinero):
    1. una ejecución completa con éxito;
    2. otra con `timeout -s INT 12 scripts/smoke-compose.sh`, que la interrumpe con la demo ya lanzada (la imagen ya está
       en caché por la primera).
    Tras cada una, `docker ps -a --filter label=com.docker.compose.project=docintel-smoke -q` y
    `docker volume ls -q --filter name=docintel-smoke_pgdata` no devuelven nada. La ejecución interrumpida tiene que
    terminar con el código `124` de `timeout`, que se anota en el informe; si no, la rama de fallo no se ha probado.
  - Para «Clave de .env ignorada por la prueba de humo»:
    - comprobar con `grep` que todas las líneas del script que llaman a `docker compose` llevan `--env-file`;
    - si existe `.env` en la raíz, anotar su `mtime` (`stat -c %Y .env`) antes y después de ejecutar el script y
      comprobar que no cambia.
  - Escenarios: `local-deployment`:
    - «Servicio PostgreSQL» / «Falta la contraseña de la base de datos».
    - «Imagen del backend» / «Tesseract y usuario en el contenedor».
    - «Red de la demo» / «Puerto publicado solo en local».
    - «Clave del LLM en tiempo de ejecución» / «Demo sin clave» y «Clave de .env ignorada por la prueba de humo».
    - «Secretos fuera del repositorio y de la imagen» / «Imagen y logs sin secretos».
    - «Datos de la demo tras reiniciar» / «Documento sin texto tras recrear los contenedores».
    - «Prueba de humo sin LLM real» / «Fichero que no es PDF en la demo» y «Limpieza al terminar».

## 8. Documentación y cierre

- [x] 8.1 Crear un `README.md` mínimo en la raíz (pendiente de confirmar por el usuario), en español:
  - qué es el proyecto, en 2 líneas;
  - requisitos: Docker con Compose v2 y, para desarrollar, Java 21;
  - `cp .env.example .env` y qué variable rellenar;
  - `docker compose up --build`;
  - un `curl` de ejemplo a `POST /api/documents` y `GET /api/documents/{id}`;
  - cómo parar (`docker compose down`) y cómo borrar los datos (`docker compose down -v`);
  - el aviso de que, con clave, cada documento nuevo cuesta dinero;
  - que `./mvnw verify` necesita Docker y cómo lanzar `scripts/smoke-compose.sh`;
  - desarrollo sin Compose: `./mvnw spring-boot:test-run` con `TestBackendApplication` y un PostgreSQL efímero.
- [x] 8.2 Ejecutar `env -u ANTHROPIC_API_KEY ./mvnw verify` desde `backend/`, con Docker en marcha, y comprobar:
  - que termina en verde;
  - que cada escenario de los tres deltas tiene al menos un test con su comentario `// Spec:` o `# Spec:`;
  - que `git diff main -- backend/src/test`, en los métodos de test que ya existían, solo contiene lo siguiente
    (añadir métodos nuevos a clases existentes está permitido):
    - las importaciones de `PostgresTestcontainer` (tarea 1.1);
    - los `TRUNCATE` de `@BeforeEach` (tareas 4.1 y 5.2);
    - las configuraciones de `@WebMvcTest` que crean `DocumentService` y el repositorio en memoria de
      `PipelineFakes` (tarea 4.1);
    - el `withBean` y el `hasSingleBean(DocumentService.class)` de `DocumentConfigurationTest` (tarea 4.1);
    - las aserciones 200 → 201 y las comparaciones estrictas sin `id` (tarea 4.1);
    - los comentarios `// Spec:` que pasan a «Estados de negocio sin error HTTP» y a «Respuesta 201 en inglés»
      (tarea 4.1);
    - los recuentos 22 → 23 y 61 → 63 de `ProblemMessagesTest` y el `type` nuevo de `ProblemTexts` (tarea 4.2);
    - las ampliaciones de `EndToEndWithFakeApiTest` (tarea 5.1) y `NoApiKeyTest` (tarea 5.2).
- [x] 8.3 Anotar en `docs/bitacora.md` las decisiones del cambio. Lo hace la sesión principal, no el implementer:
  - modelo híbrido con `jsonb`;
  - formato propio y versionado;
  - texto de las páginas guardado;
  - duplicados por SHA-256 y carrera aceptada;
  - sin transacción alrededor del LLM;
  - 201/200 y `document-not-found`;
  - Docker obligatorio en los tests;
  - la demo con Compose.
- [x] 8.4 Ejecutar `openspec validate add-persistence-docker --strict` y comprobar que pasa.
