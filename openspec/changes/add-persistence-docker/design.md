# Diseño: add-persistence-docker

## Contexto

- `DocumentPipeline.process(byte[], fileName)` (núcleo de `document`, sin Spring) devuelve `PipelineResult`:
  `Rejected`, `Failed` o `Completed`. `Completed` lleva:
  - el `ProcessedDocument`, con las páginas **y su texto**, los avisos y los metadatos;
  - la clasificación, la extracción y la validación, como `Optional`;
  - el `LlmUsage`.
  Sus constructores comprueban invariantes.
- `DocumentController` llama al pipeline y mapea `Completed` con `DocumentResponseMapper`. Los mensajes de hallazgos y
  avisos se generan en el idioma de la petición a partir de `code` + `args`, gracias a `add-api-i18n`.
- Spring Boot 4.2 y Jackson 3 (`tools.jackson`). Jackson 2 (`com.fasterxml`) solo lo trae el SDK de Anthropic, y
  ArchUnit lo limita al adaptador de Claude.
- Hay tests con el contexto completo de Spring: `BackendApplicationTests`, `EndToEndWithFakeApiTest`, `NoApiKeyTest`,
  `RealServerMultipartTest` y los de servidor real. Los de la API usan `@WebMvcTest` con `PipelineFakes`.

## Decisiones

### 1. Modelo híbrido: columnas, `jsonb` y dos tablas auxiliares

| Tabla | Contenido |
|-------|-----------|
| `document` | `id uuid PK`, `sha256 char(64) NOT NULL` con `CONSTRAINT uk_document_sha256 UNIQUE`, `file_name text NULL`, `size_bytes bigint`, `page_count int`, `status varchar(20)`, `outcome varchar(20)`, `document_type varchar(20) NULL`, `created_at timestamptz`, `result_format_version smallint`, `result jsonb` |
| `document_content` | `document_id uuid PK` con FK a `document` y `ON DELETE CASCADE`, `content bytea NOT NULL` |
| `llm_call` | `id bigint GENERATED ALWAYS AS IDENTITY PK`, `document_id uuid` con FK y `ON DELETE CASCADE`, `position smallint`, `stage varchar(20)`, `provider text`, `model text`, `prompt_version text`, `input_tokens bigint`, `output_tokens bigint`, `latency_millis bigint`, `estimated_cost_usd numeric NULL`, con `UNIQUE (document_id, position)` |

Todas las columnas son `NOT NULL` salvo las marcadas `NULL`. `document_type` vale `INVOICE`, `DELIVERY_NOTE`,
`UNSUPPORTED` o `NULL` (ambiguo o sin texto), igual que `documentType` en la API. Se añaden restricciones `CHECK` en
`status`, `outcome`, `stage` y `sha256 ~ '^[0-9a-f]{64}$'`. Que la longitud del PDF guardado coincida con
`size_bytes` no se comprueba en SQL, porque cruza dos tablas: lo garantiza el constructor de `NewDocument`
(decisión 4).

Por qué un `jsonb` para el resultado y no tablas:

- La extracción es un árbol profundo y distinto por tipo: factura con partes, líneas, desglose y retención; albarán
  con otras partes y otras líneas. En tablas serían unas 10 tablas que habría que migrar cada vez que cambie el
  esquema de extracción.
- Hoy no hay ninguna consulta por campo extraído: listados y búsqueda quedan fuera. Lo que sí se consultará (estado,
  tipo, fecha, hash y coste) va en columnas o en `llm_call`.
- El resultado se lee y se escribe entero. Un único documento JSON es más simple de mantener coherente.

Por qué `llm_call` es una tabla: la evaluación y la comparación de modelos necesitan agregar tokens y coste por
modelo y por versión de prompt con SQL normal. CLAUDE.md exige registrarlos.

Por qué `document_content` está aparte: el PDF ocupa hasta 10 MiB y ni la consulta ni la detección de duplicados lo
necesitan. Separarlo evita cargarlo por accidente sin depender de la carga perezosa de atributos de Hibernate, que
exige instrumentar el bytecode. `DocumentEntity` **no tiene ninguna asociación** con `DocumentContentEntity`: las dos
entidades comparten el id y se guardan juntas en `DocumentWriter.insert`. Un test con las `Statistics` de Hibernate
(o contando las sentencias SQL) comprueba que `findById` y `findBySha256` no consultan `document_content`.
`llm_call` se lee con una consulta propia ordenada por `position`, también sin asociación.

Alternativas descartadas:

- **Todo en tablas.** Se descarta por lo explicado arriba. Si la revisión humana necesita editar campo a campo, lo
  decidirá su propio cambio, y podrá derivar tablas a partir del `jsonb`.
- **Todo en `jsonb`, también las llamadas.** Se descarta porque obligaría a hacer las agregaciones de la evaluación
  sobre JSON.

### 2. Formato del resultado: propio, versionado y estricto

- `result_format_version` = `1`. Un número distinto al leer lanza `IllegalStateException` (en la API, 500
  `internal-error`). Si el formato cambia en el futuro, se crea una versión 2 con su migración, y el lector conoce
  las dos.
- Formato v1 (claves en camelCase, todas presentes y `null` cuando falta el dato):

```json
{
  "processing": {
    "durationNanos": 123456789,
    "ocrPages": [2],
    "pages": [{ "number": 1, "source": "NATIVE", "ocrDpi": null, "text": "FACTURA Nº F-2026/001\n…" }],
    "warnings": [{ "code": "OCR_UNAVAILABLE", "page": 2, "message": "<diagnóstico>", "args": ["2"] }]
  },
  "classification": { "candidates": ["INVOICE"], "reason": "Contiene 'FACTURA Nº F-2026/001'" },
  "extraction": {
    "type": "INVOICE",
    "fields": { "total": { "value": "181.50", "page": 1, "quote": "TOTAL 181,50" } },
    "formatIssues": [{ "path": "issueDate", "rawValue": "31/02/2026", "page": 1, "quote": "Fecha: 27/11/2026" }]
  },
  "validation": {
    "decision": "NEEDS_REVIEW",
    "findings": [{ "code": "TOTAL_INCOHERENTE", "severity": "ERROR", "path": "total", "args": ["180.00", "181.50"] }]
  }
}
```

- `fields` tiene todos los campos del tipo, con los nombres de `InvoiceExtraction` o `DeliveryNoteExtraction`, y
  cada hoja es `{value, page, quote}`:
  - Los `BigDecimal` se guardan como cadena con `toPlainString()`, conservando la escala (`"150.00"`, `"21"`).
  - Las fechas se guardan como `"YYYY-MM-DD"`, `packageCount` como número, `receiptSignaturePresent` como booleano y
    el texto tal cual.
  - Las listas vacías se guardan como `[]`.
- `classification`, `extraction` y `validation` son `null` cuando `Completed` no los lleva.
- `fileName`, `sizeBytes`, `pageCount`, `status` y `outcome` van en columnas y no se repiten en el JSON.
- Los metadatos de la extracción (`ExtractionResult.metadata()`) no se guardan en el JSON. Al leer, se reconstruyen
  a partir de la llamada `EXTRACTION` de `llm_call`, si la hay. El pipeline añade esa llamada exactamente cuando la
  extracción trae metadatos.
- `ProcessingWarning.message` se guarda porque el record lo exige, pero la API sigue sin devolverlo.
- **Implementación:**
  - Records propios en `document.persistence` (por ejemplo `StoredResultV1`) y un `ResultJsonCodec` con un
    `JsonMapper` de Jackson 3 construido por el propio codec, no el bean de Spring. Así, cambiar la configuración JSON
    de la API no cambia lo que se guarda.
  - El codec rechaza propiedades desconocidas y propiedades obligatorias ausentes; la configuración se fija de forma
    explícita.
  - No depende de `document.api` ni de `com.fasterxml.jackson`.
  - Al leer, reconstruye los records del dominio, que vuelven a comprobar sus invariantes.
- **Columna `jsonb` desde JPA:**
  - La entidad mapea el JSON como `String` con `@JdbcTypeCode(SqlTypes.JSON)`, así que Hibernate no serializa ningún
    objeto.
  - Si la versión de Hibernate no lo envía como `jsonb`, el plan B es `@ColumnTransformer(write = "?::jsonb")`.
  - El test de la tarea 3.1 comprueba `pg_typeof(result) = 'jsonb'`.

### 3. Se guarda el texto de las páginas (pendiente de confirmar)

- `ProcessedDocument` exige el texto de cada página. Guardarlo permite reconstruir el `Completed` exacto, con
  igualdad de records, sin volver a pasar el OCR.
- La revisión humana necesitará el texto para comprobar las citas de los campos corregidos (`QuoteSupportRule`).
- **Privacidad.** El PDF original ya se guarda, así que el texto no añade datos nuevos. La API no lo devuelve
  (requisito vigente «Contrato JSON de la respuesta») y no se registra en el log.
- **Alternativa descartada:** un modelo de lectura sin texto. Obliga a duplicar el mapeo de la API en dos tipos de
  entrada y no sirve para la revisión.

### 4. Puerto, servicio y tipos del núcleo (sin Spring)

Todo esto vive en `com.docintel.document`, y la regla vigente de ArchUnit lo mantiene sin Spring, `jakarta` ni
Jackson:

- `StoredDocument(UUID id, String sha256, Instant createdAt, PipelineResult.Completed result)`.
- `NewDocument(UUID id, String sha256, Instant createdAt, byte[] content, PipelineResult.Completed result)`:
  - `sha256` debe ser 64 caracteres hexadecimales en minúscula;
  - `content` no puede estar vacío, y su longitud debe ser igual a `result.processing().metadata().sizeBytes()`;
  - el constructor guarda una copia de `content`.
- `DocumentRepository` (puerto):
  - `Optional<StoredDocument> findById(UUID)`;
  - `Optional<StoredDocument> findBySha256(String)`;
  - `void save(NewDocument)`, que lanza `DuplicateDocumentException(sha256)` si el hash ya existe.
- `DocumentService(DocumentPipeline, DocumentRepository, Clock, Supplier<UUID>)`:
  - `SubmissionResult submit(byte[] content, String fileName)`;
  - `Optional<StoredDocument> find(UUID id)`.
- `SubmissionResult` (sealed):
  - `Created(StoredDocument)`;
  - `Duplicate(StoredDocument)`;
  - `Rejected(PipelineResult.Rejected)`;
  - `Failed(PipelineResult.Failed)`.

Pasos de `submit`:

1. Calcula el SHA-256 de `content` (`MessageDigest`, hexadecimal en minúscula).
2. `findBySha256`: si encuentra el documento, devuelve `Duplicate` sin llamar al pipeline.
3. Llama a `pipeline.process(content, fileName)`. `Rejected` y `Failed` se devuelven tal cual y no se guardan.
4. Con `Completed`, crea `NewDocument` con `idSupplier.get()` y `clock.instant().truncatedTo(MICROS)`, porque
   `timestamptz` guarda microsegundos.
5. `save`. Si lanza `DuplicateDocumentException`, vuelve a buscar por hash y devuelve `Duplicate` con el documento
   ganador. Si no lo encuentra, lanza `IllegalStateException`.
6. Registra en el log, en español, `Documento guardado: id=<id>` o `Documento duplicado: id=<id>`, sin el nombre del
   fichero, el texto ni las citas.

En Spring:

- `document.config.DocumentConfiguration` crea el bean `DocumentService` con `Clock.systemUTC()` y
  `UUID::randomUUID`.
- `document.persistence.JpaDocumentRepository` implementa el puerto con dos interfaces de Spring Data
  (`DocumentEntityRepository` y `LlmCallEntityRepository`), las entidades JPA y el codec.

### 5. Transacciones: nunca alrededor del LLM

- `DocumentService` no es un bean transaccional: no puede serlo, porque no conoce Spring. El controlador tampoco
  abre transacciones.
- La única transacción es la de `save`. Inserta `document`, `document_content` y las filas de `llm_call`, y hace
  `flush` dentro de la transacción para que la violación de `uk_document_sha256` salte ahí.
- **Sin `merge` para un documento nuevo.** El id lo asigna el servicio, así que `save()` de Spring Data con un id no
  nulo haría `merge`: un `SELECT` previo y, ante un id repetido, una actualización en lugar de un error. Por eso:
  - `DocumentEntity` y `DocumentContentEntity` implementan `Persistable<UUID>` con `isNew()` a `true` cuando se
    crean para guardar (un campo `@Transient` que se pone a `false` en `@PostLoad` y `@PostPersist`);
  - o bien se usa `EntityManager.persist` y después `flush`.
  Lo elige el implementer. En los dos casos, un id repetido produce una violación de la clave primaria, no una
  actualización (escenario «Mismo id con otro hash»).
- **Traducción a `DuplicateDocumentException`** (que extiende `RuntimeException`):
  - `JpaDocumentRepository` es un `@Component` sin anotar con `@Repository`, para que la traducción de excepciones de
    Spring no envuelva nada sin control. Delega la escritura en un bean transaccional interno
    (`DocumentWriter.insert`, con `@Transactional`), que hace `persist` + `flush`.
  - `save` llama a `DocumentWriter.insert` y captura la excepción **al volver del proxy transaccional**, cuando la
    transacción ya se ha deshecho. La excepción llega como `DataIntegrityViolationException` (las interfaces de
    Spring Data sí traducen) o como `jakarta.persistence.PersistenceException`.
  - El adaptador recorre la cadena de causas hasta encontrar `org.hibernate.exception.ConstraintViolationException`
    y lee `getConstraintName()`. Si es `uk_document_sha256` (sin distinguir mayúsculas), lanza
    `DuplicateDocumentException(sha256)`. Si no, relanza la excepción original sin cambios.
  - Como la comprobación se hace fuera de la transacción, no queda ninguna fila a medias y la sesión no se reutiliza
    después del error.
- `findById` y `findBySha256` usan transacciones de solo lectura y cortas.
- `spring.jpa.open-in-view=false`: así ninguna sesión de Hibernate queda abierta durante la petición HTTP, mientras
  el pipeline espera al LLM.
- ArchUnit limita `org.springframework.transaction..` a `document.persistence`. Un test de contexto completo
  comprueba que, mientras el clasificador trabaja, no hay ninguna transacción activa.

### 6. Duplicados y carreras

- El hash se calcula **antes** del procesado. Un duplicado no pasa ni por PDFBox, ni por el OCR, ni por el LLM.
- Un duplicado devuelve el documento **tal como se guardó**, incluidos `processing.fileName` y
  `processing.durationMillis` de la primera subida y el `llm` de la primera subida, que es lo que costó procesarlo.
  Ninguna llamada nueva se suma.
- **Carrera:** dos subidas simultáneas del mismo PDF pueden pasar las dos el paso 2 y llamar las dos al LLM. Gana la
  primera que guarda; la segunda recibe `DuplicateDocumentException` y devuelve el documento ganador con 200.
  - **Se acepta:** es una demo local de un solo usuario, la ventana es la duración del procesado y el coste máximo es
    una extracción extra.
  - Las llamadas de la subida perdedora no se guardan en `llm_call`. Quedan en la línea de log del pipeline (tokens y
    coste), que ya existe.
  - **Alternativa descartada:** insertar antes una fila «en proceso» o tomar un bloqueo consultivo. Exige estados
    intermedios, limpiar si el LLM falla y una transacción o un bloqueo durante la llamada, justo lo que se quiere
    evitar.
- Un rechazo o un fallo no deja nada guardado, así que repetir la subida vuelve a procesar el fichero. Tras un 503
  por falta de clave, configurar la clave y repetir funciona.

### 7. API

- `POST /api/documents`:
  - `Created` → 201, con `Location: /api/documents/{id}` (ruta relativa, con `ResponseEntity.created`).
  - `Duplicate` → 200, sin `Location`.
  - `Rejected` y `Failed` siguen yendo a `DocumentRejectedException` y `LlmFailureException`, sin cambios.
- **Cuerpo:** `DocumentResponse` añade `id` (cadena UUID) como primer campo. `DocumentResponseMapper.toResponse`
  pasa a recibir `StoredDocument`. El resto del contrato no cambia.
- `GET /api/documents/{id}`, con `produces = application/json`:
  - La variable de ruta se recibe como `String` y se convierte con `UUID.fromString` dentro de un `try`. Así, una
    variable que no es un UUID no produce `MethodArgumentTypeMismatchException`, que hoy acabaría en 500.
  - Un id que no es un UUID se trata como inexistente: 404 `document-not-found`. Ese id no puede identificar ningún
    documento, y responder 400 obligaría a crear otro `type` sin aportar nada al cliente.
  - El cuerpo se mapea en el idioma de la petición. `Content-Language` y `Vary` ya los pone `ContentLanguageFilter`
    en todas las rutas.
- **Nuevo `type` `document-not-found`**, en lugar de reutilizar `not-found`, porque el `detail` de este último dice
  «La ruta solicitada no existe», y aquí la ruta existe.

| Clave | es | en |
|-------|----|----|
| `problem.document-not-found.title` | Documento no encontrado | Document not found |
| `problem.document-not-found.detail` | No existe ningún documento con ese identificador. | There is no document with that identifier. |

- Los `type` pasan de 22 a 23, y las claves de las tablas de mensajes de 61 a 63.
- `GET /api/documents` (sin id) sigue dando 405 con `Allow: POST`. `POST /api/documents/{id}` da 405 con
  `Allow: GET`.

### 8. El pipeline no cambia

`DocumentPipeline`, `PipelineResult` y sus invariantes siguen igual. El servicio los envuelve. Los requisitos de
`document-pipeline` siguen siendo válidos.

### 9. Tests: Docker obligatorio en el build (pendiente de confirmar)

- **Dependencias** (versiones del BOM de Spring Boot): `spring-boot-starter-data-jpa`, `spring-boot-starter-flyway`,
  `org.flywaydb:flyway-database-postgresql` y `org.postgresql:postgresql` (runtime). En test, además,
  `spring-boot-testcontainers` y los módulos de Testcontainers para JUnit 5 y PostgreSQL.
- **Contenedor compartido.** Una clase de soporte de test, `PostgresTestcontainer`, con un único contenedor estático
  y `@ServiceConnection`. Todos los tests de contexto completo la importan. La imagen es la constante
  `PostgresTestcontainer.IMAGE`, igual a la de `compose.yaml`, y un test lo comprueba.
- **Aislamiento.** Los tests de contexto completo que suben documentos vacían las tablas en `@BeforeEach`
  (`TRUNCATE document CASCADE` con `JdbcTemplate`). Sin esto, otro test que haya guardado la misma factura haría que
  la subida fuera un duplicado.
- **`@WebMvcTest`** no carga JPA. Su configuración de test crea `DocumentService` con el pipeline de `PipelineFakes`,
  un `InMemoryDocumentRepository` (en test), un reloj fijo y un generador de UUID. `PipelineFakes.reset()` vacía
  también el repositorio, de modo que cada test empieza sin documentos.
- **Repositorio en memoria.** Imita el puerto: lanza `DuplicateDocumentException` y puede simular una carrera. Se
  configura para que la primera búsqueda por hash no encuentre nada y `save` choque con un documento guardado
  entretanto.
- **Por qué Docker en el build normal y no una etiqueta `db`:**
  - Con JPA en el classpath, todo `@SpringBootTest` necesita una base de datos.
  - Con una etiqueta habría que excluir la autoconfiguración de JPA, Flyway y `DataSource` en cada test de contexto
    completo y sustituir el repositorio. El build normal dejaría de probar el cableado real.
  - Contrapartida: `./mvnw verify` exige el daemon de Docker. Sin él, Testcontainers falla con un error claro.
- Los perfiles `ocr` y `llm` no cambian. Ningún test llama al LLM real.

### 10. Imagen y Compose

- **`backend/Dockerfile`, multietapa:**
  - **Etapa `build`:** imagen de Maven con Temurin 21 y versión fija. Copia `pom.xml` y `.mvn` primero, para cachear
    las dependencias, y ejecuta `./mvnw -B -DskipTests package`. Los tests no se ejecutan dentro de la imagen porque
    necesitan Docker; se ejecutan con `./mvnw verify`.
  - **Etapa final:** `eclipse-temurin` 21 JRE con etiqueta completa y fija, nunca `latest` ni solo `21`, sobre Ubuntu.
    `apt-get install --no-install-recommends tesseract-ocr tesseract-ocr-spa` y limpieza de las listas de apt.
  - Usuario de sistema `docintel` con UID 10001 y `USER 10001`. `EXPOSE 8080` y `ENTRYPOINT ["java", "-jar",
    "/app/app.jar"]`.
  - Sin `ARG` ni `ENV` con claves o contraseñas.
- **`backend/.dockerignore`:** `.env`, `.env.*`, `target/`, `.git/`, `.idea/` y `*.iml`.
- **`compose.yaml`, en la raíz:**
  - **`postgres`:**
    - `image: postgres:17.x-alpine`, con versión menor fija; el implementer elige una etiqueta que exista.
    - `POSTGRES_DB`, `POSTGRES_USER` y `POSTGRES_PASSWORD` con la sintaxis `${VAR:?mensaje}`, para que Compose falle
      con un mensaje claro si falta alguna.
    - `healthcheck` con `pg_isready -U $${POSTGRES_USER} -d $${POSTGRES_DB}`.
    - Volumen con nombre `pgdata` montado en `/var/lib/postgresql/data`.
    - Sin `ports`.
  - **`backend`:**
    - `build: ./backend` y `ports: ["127.0.0.1:8080:8080"]`.
    - `depends_on: { postgres: { condition: service_healthy } }`.
    - `environment`:
      - `SERVER_ADDRESS: 0.0.0.0`;
      - `SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/${POSTGRES_DB:?…}`;
      - `SPRING_DATASOURCE_USERNAME` y `SPRING_DATASOURCE_PASSWORD`, tomadas de las variables `POSTGRES_*`;
      - `ANTHROPIC_API_KEY: ${ANTHROPIC_API_KEY:-}`.
    - **Sin `env_file`.** Con interpolación, una variable del shell tiene prioridad sobre `.env`, y la prueba de humo
      lo aprovecha para forzar la clave vacía. Con `env_file`, el valor de `.env` llegaría directamente al
      contenedor.
- **`application.properties`:**
  - `spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/docintel`, sin usuario ni contraseña;
  - `spring.jpa.hibernate.ddl-auto=validate`;
  - `spring.jpa.open-in-view=false`;
  - `server.address=127.0.0.1` se queda.
- **`.env.example`** con `POSTGRES_DB=docintel`, `POSTGRES_USER=docintel`, `POSTGRES_PASSWORD=cambia-esta-clave` y
  `ANTHROPIC_API_KEY=` vacía. `.gitignore` ya ignora `.env` y deja pasar `.env.example`.

### 11. Prueba de humo y verificación del QA

- `scripts/smoke-compose.sh` (bash, `set -euo pipefail`):
  - Todas las órdenes usan `docker compose -f compose.yaml -p docintel-smoke --env-file "$TMP_ENV"`, desde la raíz
    del repositorio. El proyecto tiene su propio volumen (`docintel-smoke_pgdata`) y no toca los datos de la demo
    del usuario.
  - **Entorno propio.** Crea con `mktemp` un fichero de entorno con `POSTGRES_DB=docintel`,
    `POSTGRES_USER=docintel`, una `POSTGRES_PASSWORD` aleatoria (`openssl rand -hex 16` o `/dev/urandom`) y
    `ANTHROPIC_API_KEY=sk-ant-ficticia-0000`. Exporta `ANTHROPIC_API_KEY=` vacía en el shell, que tiene prioridad
    en la interpolación. Así se prueba que la clave del fichero se ignora **sin leer ni tocar el `.env` del
    usuario**. Si el forzado fallara, la clave ficticia daría un 401 gratuito, no un gasto.
  - `down -v` **al empezar** (restos de una ejecución anterior) y en un `trap` de `EXIT`, `INT` y `TERM`, que borra
    también el fichero temporal.
  - Si el puerto 8080 está ocupado, se para con un mensaje claro.
  - `compose.yaml` no fija `container_name`, así que los nombres de los contenedores llevan el prefijo del proyecto y
    no chocan con la demo. Un test estático lo comprueba.
  - **Salvaguarda de coste.** Antes de enviar ningún PDF, ejecuta
    `docker compose exec backend sh -c 'test -z "$ANTHROPIC_API_KEY"'`. Si la clave no está vacía, aborta sin
    imprimirla. Así, aunque el forzado fallara, el script nunca llega a enviar `factura.pdf` con la clave real de
    `.env`.
- Pasos:
  1. `up --build -d`, y espera hasta 120 s a que el backend responda.
  2. Sube unos bytes `PK…`: 422 `file-not-a-pdf`.
  3. Sube `scripts/smoke/factura.pdf`: 503 `llm-not-configured`.
  4. Sube `scripts/smoke/blanco.pdf`, una página en blanco. El OCR real no encuentra texto, el resultado es `NO_TEXT`,
     **no se llama al LLM** y la respuesta es 201 con su `id`.
  5. `down` sin `-v` y `up -d` otra vez: los contenedores se recrean y el volumen se conserva. `GET` del `id` da 200
     con `outcome` `NO_TEXT`, y volver a subir `blanco.pdf` da 200 con el mismo `id`.
  6. Comprueba también:
     - que `docker compose port backend 8080` es `127.0.0.1:8080`;
     - que `tesseract --list-langs` dentro del contenedor incluye `spa`;
     - que `id -u` no es 0;
     - que ni `docker image inspect` ni `docker history --no-trunc` contienen `ANTHROPIC_API_KEY=<algo>` ni la
       contraseña;
     - que los logs del backend no contienen la contraseña.
- Así se prueba la persistencia tras el reinicio **sin LLM real y sin coste**. Una prueba real con factura y clave
  queda como opción manual, siempre con confirmación del usuario.
- Los dos PDF se generan una vez con `TestPdfs` y se suben al repositorio. Un test JUnit comprueba que siguen siendo
  lo que se espera:
  - `factura.pdf` = `PipelineFixtures.invoicePdf()`, es decir,
    `TestPdfs.nativeText(PipelineFixtures.fixtureText(RawFixtures.INVOICE_F_2026_001))`;
  - `blanco.pdf` = `TestPdfs.blank(1)`.
  El test compara el texto que extrae `PdfTextExtractor`, no los bytes, porque PDFBox puede cambiar los bytes entre
  versiones.
- Los escenarios que solo se pueden comprobar con Docker en marcha se trazan en el script con comentarios `# Spec:`.
  El resto tiene tests JUnit estáticos sobre `compose.yaml`, `Dockerfile`, `.dockerignore` y `.env.example`, que
  corren en `./mvnw verify`.

### 12. Desarrollo sin Compose

- En test, `TestBackendApplication` (en `com.docintel`):
  `SpringApplication.from(BackendApplication::main).with(PostgresTestcontainerConfiguration.class).run(args)`.
  `PostgresTestcontainerConfiguration` es una `@TestConfiguration` que importa el contenedor de `PostgresTestcontainer`
  (`@ImportTestcontainers`).
- Se lanza con `./mvnw spring-boot:test-run` desde `backend/`. Arranca la aplicación contra un PostgreSQL de
  Testcontainers efímero: los datos se pierden al pararla. Es útil para desarrollar sin construir la imagen.
- No lleva escenario propio porque es una herramienta de desarrollo, no un comportamiento del producto. Lo cubre el
  arranque de los tests de contexto completo, que usan el mismo contenedor.
- El README lo documenta junto a `docker compose up --build`.

## Riesgos

- **Docker obligatorio para los tests.** Si el daemon no está arrancado, `./mvnw verify` falla. Se documenta en el
  README y en `tasks.md`.
- **Resultados que no se reprocesan.** Un `NO_TEXT` guardado porque el OCR no estaba disponible, o un `AMBIGUOUS`, se
  queda así: el duplicado devuelve el resultado guardado. Reprocesar queda fuera. Para repetir el procesado hay que
  borrar el documento o el volumen.
- **JSON con Hibernate y dos Jackson en el classpath.** Mapear un `String` evita que Hibernate elija un
  `FormatMapper`. El test de `pg_typeof` detecta cualquier desviación.
- **`ddl-auto=validate` y los tipos de columna.** Hibernate compara el tipo JDBC de la columna con el que espera del
  campo. Los casos conocidos y su solución:
  - `char(64)` (`sha256`) frente a `String`: Hibernate espera `varchar` y protesta con `bpchar`. Se anota el campo
    con `@JdbcTypeCode(SqlTypes.CHAR)` o con `columnDefinition = "char(64)"`. También se puede cambiar la columna a
    `varchar(64)` con el `CHECK` de formato, decidiéndolo en la migración V1 antes de subirla.
  - `smallint` (`result_format_version`, `position`): el campo Java es `short`. Con `int`, Hibernate espera
    `integer` y la validación falla.
  - `timestamptz` (`created_at`) con `Instant`: Hibernate 6.2 y posteriores lo mapean a `timestamp(6) with time
    zone`, que es compatible. Si la validación protestara, se fija `hibernate.type.preferred_instant_jdbc_type` o
    `@JdbcTypeCode(SqlTypes.TIMESTAMP_UTC)`. El reloj ya trunca a microsegundos.
  - `numeric` sin precisión (`estimated_cost_usd`) con `BigDecimal`: Hibernate valida el tipo, no la precisión. Si
    protestara, se usa `columnDefinition = "numeric"`. Así se conserva la escala exacta del coste (`0.000125`).
  - `jsonb` con `String`: véase la decisión 2.
  - `uuid` con `UUID` y `bytea` con `byte[]`: compatibles por defecto. Para `byte[]` se usa `@JdbcTypeCode(SqlTypes.VARBINARY)`
    si Hibernate esperara `oid`.
  - El escenario «Esquema que no coincide con las entidades» y el arranque de todos los tests de contexto completo
    detectan cualquier desajuste.
- **Tamaño de la base de datos.** Cada documento guarda hasta 10 MiB de PDF más su texto. Es aceptable para una demo
  local. `docker compose down -v` borra los datos.
- **Etiquetas de imagen.** El implementer debe comprobar que las etiquetas fijadas existen al construir. La prueba de
  humo falla si no existen.
