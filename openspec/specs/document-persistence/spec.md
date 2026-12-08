# document-persistence Specification

## Purpose

Define cómo se guardan en PostgreSQL los documentos completados y cómo se recuperan. Cubre el esquema con Flyway, el
formato del resultado, las llamadas al LLM, la unicidad por SHA-256 y el servicio de aplicación que evita volver a
procesar un duplicado sin abrir transacciones durante la llamada al LLM. En sus escenarios:

- **«El servicio de prueba»** es `DocumentService` sin Spring, con estas piezas:
  - el pipeline de prueba de `document-pipeline`;
  - un repositorio en memoria vacío;
  - un reloj fijo en `2026-12-02T10:00:00.123456789Z`;
  - un generador que devuelve `11111111-1111-1111-1111-111111111111` y después `22222222-2222-2222-2222-222222222222`.
- **«El repositorio de prueba»** es el adaptador JPA sobre PostgreSQL de Testcontainers, con las migraciones
  aplicadas y las tablas vacías.
- **«Guardar un resultado»** significa guardar con el repositorio de prueba un `NewDocument` con:
  - el id `11111111-1111-1111-1111-111111111111`;
  - el SHA-256 de los bytes del PDF;
  - `createdAt` `2026-12-02T10:00:00.123456Z`;
  - esos bytes;
  - el `Completed` que da el pipeline de prueba.
- «La factura completa», «el PDF de la factura» y los metadatos de clasificación y de extracción son los de
  `document-pipeline` y `document-api`.

## Requirements

### Requirement: Esquema creado por Flyway
El esquema DEBE (MUST) crearse solo con migraciones de Flyway en `db/migration`: `V1__create_document_tables.sql`, con
las tablas `document`, `document_content` y `llm_call`, y `V2__add_document_review.sql`, con la revisión. La configuración
DEBE fijar `spring.jpa.hibernate.ddl-auto=validate` y `spring.jpa.open-in-view=false`. Hibernate NO DEBE crear ni modificar
tablas.

#### Scenario: Migración sobre una base vacía
- **DADO** (GIVEN) un PostgreSQL de Testcontainers vacío
- **CUANDO** (WHEN) arranca el contexto completo de Spring
- **ENTONCES** (THEN) `flyway_schema_history` tiene dos filas, con `version` `"1"` y `"2"`, las dos con `success` `true`
- **Y** existen las tablas `document`, `document_content`, `llm_call` y `review_action`
- **Y** `document.sha256` tiene la restricción única `uk_document_sha256`
- **Y** `document.result` es de tipo `jsonb` y `document_content.content` es de tipo `bytea`

#### Scenario: Configuración de JPA
- **DADO** (GIVEN) el contexto completo de Spring con PostgreSQL de Testcontainers
- **CUANDO** (WHEN) se consultan las propiedades del entorno
- **ENTONCES** (THEN) `spring.jpa.hibernate.ddl-auto` vale `"validate"` y `spring.jpa.open-in-view` vale `"false"`

#### Scenario: Esquema que no coincide con las entidades
- **DADO** (GIVEN) un contenedor PostgreSQL propio del test, con las migraciones aplicadas y después
  `ALTER TABLE llm_call DROP COLUMN prompt_version`
- **CUANDO** (WHEN) arranca el contexto completo de Spring contra ese contenedor
- **ENTONCES** (THEN) el contexto no arranca y la causa menciona `prompt_version`

### Requirement: Datos del documento guardado
Guardar un `NewDocument` DEBE (MUST) insertar, en una sola transacción:

- una fila en `document` con `id`, `sha256`, `file_name`, `size_bytes`, `page_count`, `status`, `outcome`,
  `document_type`, `created_at`, `result_format_version` igual a 1, `review_version` igual a 0 y `review_status` con el
  estado inicial de `document-review`;
- una fila en `document_content` con los bytes exactos del PDF.

#### Scenario: Factura guardada
- **DADO** (GIVEN) el repositorio de prueba
- **CUANDO** (WHEN) se guarda el resultado de la factura completa con el PDF de la factura y el nombre `"factura.pdf"`
- **ENTONCES** (THEN) la fila de `document` tiene:
  - `file_name` `"factura.pdf"`;
  - `size_bytes` igual a la longitud del PDF y `page_count` `1`;
  - `status` `"VALID"`, `outcome` `"EXTRACTED"` y `document_type` `"INVOICE"`;
  - `created_at` `2026-12-02T10:00:00.123456Z` y `result_format_version` `1`;
  - `review_status` `"NOT_REQUIRED"` y `review_version` `0`
- **Y** `document_content.content` de ese id es igual, byte a byte, al PDF de la factura

#### Scenario: Documento ambiguo sin nombre
- **DADO** (GIVEN) el repositorio de prueba
- **CUANDO** (WHEN) se guarda el resultado de un PDF generado de 1 página con `"ALBARÁN-FACTURA Nº 77"`, sin nombre
  de fichero (`null`) y con un clasificador falso que devuelve `[INVOICE, DELIVERY_NOTE]`
- **ENTONCES** (THEN) la fila tiene `file_name` `NULL`, `document_type` `NULL`, `status` `"NEEDS_REVIEW"`,
  `outcome` `"AMBIGUOUS"` y `review_status` `"PENDING"`

### Requirement: Formato del resultado guardado
La columna `result` DEBE (MUST) usar el formato v1 del diseño: páginas con su texto, avisos con `args`, clasificación,
campos `{value, page, quote}` (decimales como cadena con su escala y fechas ISO 8601), incidencias de formato y
hallazgos con `code`, `severity`, `path` y `args`. Leer una versión desconocida, una propiedad desconocida o un
resultado sin una propiedad obligatoria DEBE lanzar `IllegalStateException`.

#### Scenario: Factura con total incoherente
- **DADO** (GIVEN) el repositorio de prueba y la factura completa, pero con `total`
  `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se guarda el resultado y se consulta `result` con SQL
- **ENTONCES** (THEN) `result->'extraction'->'fields'->'total'` es `{"value": "180.00", "page": 1, "quote": "TOTAL 181,50"}`
- **Y** `result->'extraction'->'fields'->'taxableBase'->>'value'` es `"150.00"` y
  `result->'extraction'->'fields'->'series'` es `{"value": null, "page": null, "quote": null}`
- **Y** `result->'validation'->'findings'` es
  `[{"code": "TOTAL_INCOHERENTE", "severity": "ERROR", "path": "total", "args": ["180.00", "181.50"]}]`

#### Scenario: Páginas, avisos e incidencias de formato
- **DADO** (GIVEN) el repositorio de prueba y la factura completa, pero con `issueDate`
  `{ value: "31/02/2026", page: 1, quote: "Fecha: 27/11/2026" }`, y un PDF de 2 páginas: la 1 con las líneas de la
  factura y la 2 escaneada, con el OCR falso respondiendo `UNAVAILABLE`
- **CUANDO** (WHEN) se guarda el resultado y se consulta `result` con SQL
- **ENTONCES** (THEN) `result->'processing'->'pages'->0->>'text'` contiene `"FACTURA Nº F-2026/001"` y
  `result->'processing'->'pages'->1->>'source'` es `"EMPTY"`
- **Y** `result->'processing'->'ocrPages'` es `[2]` y `result->'processing'->'warnings'` tiene un único elemento,
  con `code` `"OCR_UNAVAILABLE"`, `page` `2` y `args` `["2"]`
- **Y** `result->'extraction'->'formatIssues'` es
  `[{"path": "issueDate", "rawValue": "31/02/2026", "page": 1, "quote": "Fecha: 27/11/2026"}]`

#### Scenario: Albarán con número y booleano
- **DADO** (GIVEN) el repositorio de prueba, un clasificador falso que devuelve `[DELIVERY_NOTE]` y un extractor falso
  con la fixture `delivery-note-alb-0457`
- **CUANDO** (WHEN) se guarda el resultado de un PDF generado de 1 página con las líneas de
  `fixtures/raw/delivery-note-alb-0457.page1.txt`
- **ENTONCES** (THEN) `result->'extraction'->'fields'->'packageCount'` es
  `{"value": 3, "page": 1, "quote": "Bultos: 3"}`, con `value` numérico
- **Y** `result->'extraction'->'fields'->'receiptSignaturePresent'->'value'` es el booleano `true`
- **Y** `result->'extraction'->'fields'->'date'->>'value'` es `"2026-11-03"` y
  `result->'extraction'->'fields'->'totalWeight'->>'value'` es `"12.5"`

#### Scenario: Documento sin texto
- **DADO** (GIVEN) el repositorio de prueba
- **CUANDO** (WHEN) se guarda el resultado de un PDF generado de 2 páginas en blanco
- **ENTONCES** (THEN) `result->'classification'`, `result->'extraction'` y `result->'validation'` son JSON `null`
- **Y** `jsonb_array_length(result->'processing'->'warnings')` es `3`

#### Scenario: Versión de formato desconocida
- **DADO** (GIVEN) el repositorio de prueba con la factura completa guardada y después
  `UPDATE document SET result_format_version = 99`
- **CUANDO** (WHEN) se busca por su id
- **ENTONCES** (THEN) se lanza `IllegalStateException` con un mensaje que contiene `"99"`

#### Scenario: Propiedad desconocida en el resultado
- **DADO** (GIVEN) el repositorio de prueba con la factura completa guardada y después
  `UPDATE document SET result = jsonb_set(result, '{processing,extra}', '1')`
- **CUANDO** (WHEN) se busca por su id
- **ENTONCES** (THEN) la búsqueda lanza `IllegalStateException` y no devuelve ningún `StoredDocument`

#### Scenario: Propiedad obligatoria ausente en el resultado
- **DADO** (GIVEN) el repositorio de prueba con la factura completa guardada y después
  `UPDATE document SET result = result #- '{processing,durationNanos}'`
- **CUANDO** (WHEN) se busca por su id y por su SHA-256
- **ENTONCES** (THEN) las dos búsquedas lanzan `IllegalStateException` y no devuelven ningún `StoredDocument`

### Requirement: Lectura sin pérdida
Buscar un documento guardado, por id o por SHA-256, DEBE (MUST) devolver un `StoredDocument` con el mismo `id`,
`sha256` y `createdAt` y un `Completed` igual al guardado, con igualdad de records. La igualdad incluye las escalas
de los decimales, la duración en nanosegundos, los textos, los avisos, los argumentos y los metadatos de las
llamadas. Un id o un hash inexistentes DEBEN dar un resultado vacío.

#### Scenario: Ida y vuelta de cada tipo de resultado
- **DADO** (GIVEN) el repositorio de prueba y, por separado, los resultados de:
  - la factura completa;
  - la factura con `total` `"180,00"` del escenario «Factura con total incoherente»;
  - el PDF de 2 páginas de «Páginas, avisos e incidencias de formato»;
  - el albarán `ALB-0457`;
  - un contrato `[UNSUPPORTED]`;
  - un `ALBARÁN-FACTURA Nº 77` ambiguo;
  - 2 páginas en blanco
- **CUANDO** (WHEN) se guarda cada uno y se busca por su id y por su SHA-256
- **ENTONCES** (THEN) las dos búsquedas devuelven un `StoredDocument` cuyo `result` es igual (`equals`) al `Completed`
  guardado, y cuyo `id`, `sha256` y `createdAt` son los del `NewDocument`

#### Scenario: Importe con muchas cifras
- **DADO** (GIVEN) el repositorio de prueba y la factura completa, pero con `total`
  `{ value: "1.234.567.890,12", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se guarda el resultado y se busca por su id
- **ENTONCES** (THEN) `total.value` de la extracción leída es `new BigDecimal("1234567890.12")`, con escala 2

#### Scenario: Documento inexistente
- **DADO** (GIVEN) el repositorio de prueba vacío
- **CUANDO** (WHEN) se busca el id `3f2b8c1e-0000-4000-8000-000000000000` y el hash formado por 64 caracteres `"0"`
- **ENTONCES** (THEN) las dos búsquedas devuelven un resultado vacío

### Requirement: Llamadas al LLM guardadas
Cada llamada de `LlmUsage` DEBE (MUST) guardarse en una fila de `llm_call`, en la misma transacción que el documento.
La fila lleva:

- la posición, empezando en 0;
- la etapa, el proveedor, el modelo exacto y la versión del prompt;
- los tokens de entrada y de salida y la latencia;
- el coste estimado, o `NULL` si no se conoce.

#### Scenario: Clasificación y extracción
- **DADO** (GIVEN) el repositorio de prueba
- **CUANDO** (WHEN) se guarda el resultado de la factura completa, con los metadatos de clasificación y de extracción
- **ENTONCES** (THEN) `llm_call`, ordenada por `position`, tiene dos filas:
  - `(0, CLASSIFICATION, anthropic, claude-haiku-5-5, classification/v1, 1000, 50, 800, 0.000125)`;
  - `(1, EXTRACTION, anthropic, claude-opus-5-5, invoice/v1, 1200, 350, 2300, 0.0118)`
- **Y** `SELECT sum(estimated_cost_usd) FROM llm_call` es numéricamente `0.011925`

#### Scenario: Coste desconocido
- **DADO** (GIVEN) el repositorio de prueba
- **CUANDO** (WHEN) se guarda el resultado de la factura completa con los metadatos de clasificación, salvo el coste,
  que es `null`
- **ENTONCES** (THEN) la fila de `position` 0 tiene `estimated_cost_usd` `NULL`
- **Y** el `LlmUsage` del documento leído tiene `totalEstimatedCostUsd()` `null` y tokens totales 2 200 y 400

#### Scenario: Sin llamadas
- **DADO** (GIVEN) el repositorio de prueba
- **CUANDO** (WHEN) se guarda el resultado de 2 páginas en blanco
- **ENTONCES** (THEN) `llm_call` no tiene ninguna fila

### Requirement: Un documento por SHA-256
`document.sha256` DEBE (MUST) ser único. Guardar un segundo `NewDocument` con un hash ya guardado DEBE lanzar
`DuplicateDocumentException` y NO DEBE dejar ninguna fila nueva en `document`, `document_content` ni `llm_call`.
Cualquier otra violación de integridad NO DEBE traducirse a esa excepción.

#### Scenario: Mismo hash con otro id
- **DADO** (GIVEN) el repositorio de prueba con la factura completa guardada con el id
  `11111111-1111-1111-1111-111111111111`
- **CUANDO** (WHEN) se guarda otro `NewDocument` con el mismo SHA-256 y el id `22222222-2222-2222-2222-222222222222`
- **ENTONCES** (THEN) se lanza `DuplicateDocumentException`
- **Y** `document` y `document_content` tienen 1 fila cada una y `llm_call` tiene 2

#### Scenario: Mismo id con otro hash
- **DADO** (GIVEN) el repositorio de prueba con la factura completa guardada con el id
  `11111111-1111-1111-1111-111111111111`
- **CUANDO** (WHEN) se guarda un `NewDocument` con ese mismo id y el SHA-256 del PDF del albarán
- **ENTONCES** (THEN) se lanza una excepción que no es `DuplicateDocumentException` y `document` sigue teniendo 1 fila

### Requirement: Documento nuevo válido
`NewDocument` DEBE (MUST) rechazar con un error de argumento inválido cualquiera de estos casos:

- un `sha256` que no tenga exactamente 64 caracteres hexadecimales en minúscula;
- un contenido nulo o vacío;
- un contenido cuya longitud no coincida con `sizeBytes` del resultado;
- un id, una fecha o un resultado nulos.

DEBE guardar una copia del contenido.

#### Scenario: Valores no válidos
- **DADO** (GIVEN) el resultado de la factura completa y el PDF de la factura
- **CUANDO** (WHEN) se construye `NewDocument`, por separado:
  - con el SHA-256 en mayúsculas;
  - con un hash de 63 caracteres;
  - con un contenido de 0 bytes;
  - con el PDF sin su último byte;
  - con el id `null`
- **ENTONCES** (THEN) todas las construcciones fallan con un error de argumento inválido

#### Scenario: Copia del contenido
- **DADO** (GIVEN) un `NewDocument` válido construido con el array del PDF de la factura
- **CUANDO** (WHEN) se cambia el primer byte de ese array después de construirlo
- **ENTONCES** (THEN) el contenido del `NewDocument` sigue empezando por `%PDF-`

### Requirement: Subida de un documento nuevo
`DocumentService.submit(content, fileName)` DEBE (MUST) funcionar sin Spring y seguir estos pasos:

1. Calcular el SHA-256 de `content` en hexadecimal en minúscula.
2. Buscar ese hash.
3. Si no existe, llevar el fichero por el pipeline.
4. Guardar el `Completed` con el id del generador y la hora del reloj truncada a microsegundos.
5. Devolver `Created` con el documento guardado.

#### Scenario: Primera subida de la factura
- **DADO** (GIVEN) el servicio de prueba con la factura completa
- **CUANDO** (WHEN) se sube el PDF de la factura con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) el resultado es `Created`, con:
  - id `11111111-1111-1111-1111-111111111111`;
  - `createdAt` `2026-12-02T10:00:00.123456Z`;
  - `sha256` igual al SHA-256 hexadecimal en minúscula del PDF, calculado en el test con `MessageDigest`;
  - un `Completed` con resultado `EXTRACTED` y estado `VALID`
- **Y** el repositorio en memoria tiene exactamente ese documento
- **Y** el clasificador falso y el extractor falso registran 1 invocación cada uno

#### Scenario: Dos documentos distintos
- **DADO** (GIVEN) el servicio de prueba con un clasificador y un extractor falsos que responden según el PDF: factura
  para el PDF de la factura y albarán `ALB-0457` para el PDF del albarán
- **CUANDO** (WHEN) se suben los dos PDF
- **ENTONCES** (THEN) los dos resultados son `Created`, con los ids `11111111-1111-1111-1111-111111111111` y
  `22222222-2222-2222-2222-222222222222`, y el repositorio tiene 2 documentos

### Requirement: Duplicado sin reprocesar
Si el hash ya está guardado, `submit` DEBE (MUST) devolver `Duplicate` con el documento tal como se guardó. NO DEBE
invocar al pipeline: ni el procesado del PDF, ni el OCR, ni el clasificador, ni el extractor. NO DEBE pedir un id
nuevo ni modificar el documento guardado.

#### Scenario: Misma factura con otro nombre
- **DADO** (GIVEN) el servicio de prueba con la factura completa y el PDF de la factura ya subido con el nombre
  `"factura.pdf"`
- **CUANDO** (WHEN) se suben los mismos bytes con el nombre `"copia.pdf"`
- **ENTONCES** (THEN) el resultado es `Duplicate`, con el id `11111111-1111-1111-1111-111111111111`, y
  `processing().metadata().fileName()` de su resultado es `"factura.pdf"`
- **Y** el clasificador falso y el extractor falso siguen registrando 1 invocación cada uno, y el generador de ids se
  ha usado una sola vez

#### Scenario: Duplicado sin volver a pasar el OCR
- **DADO** (GIVEN) el servicio de prueba con la factura completa y un PDF de 2 páginas (la 1 con las líneas de la
  factura y la 2 escaneada), con el OCR falso respondiendo `UNAVAILABLE`, ya subido una vez
- **CUANDO** (WHEN) se suben otra vez los mismos bytes
- **ENTONCES** (THEN) el resultado es `Duplicate` y el OCR falso sigue registrando 1 invocación

### Requirement: Carrera entre dos subidas
Si `save` lanza `DuplicateDocumentException` porque otra subida guardó el mismo hash entretanto, `submit` DEBE (MUST)
devolver `Duplicate` con el documento que guardó la otra subida, y NO DEBE guardar sus propias llamadas al LLM. Si
después de la excepción no encuentra el documento, DEBE lanzar `IllegalStateException`.

#### Scenario: Otra subida guarda primero
- **DADO** (GIVEN) el servicio de prueba con la factura completa y un repositorio en memoria configurado así:
  - la primera búsqueda por hash no encuentra nada;
  - justo antes del primer `save` guarda otro documento con el mismo hash y el id
    `99999999-9999-9999-9999-999999999999`
- **CUANDO** (WHEN) se sube el PDF de la factura
- **ENTONCES** (THEN) el resultado es `Duplicate` con el id `99999999-9999-9999-9999-999999999999`
- **Y** el repositorio tiene un único documento y el clasificador falso registra 1 invocación

#### Scenario: Duplicado que no aparece
- **DADO** (GIVEN) el servicio de prueba con la factura completa y un repositorio cuyo `save` lanza siempre
  `DuplicateDocumentException` y cuya búsqueda por hash nunca encuentra nada
- **CUANDO** (WHEN) se sube el PDF de la factura
- **ENTONCES** (THEN) se lanza `IllegalStateException`

### Requirement: Rechazos y fallos sin guardar
`submit` DEBE (MUST) devolver `Rejected` o `Failed` con el resultado del pipeline sin cambios y NO DEBE guardar nada.
Volver a subir esos mismos bytes DEBE llevarlos otra vez por el pipeline.

#### Scenario: Fichero que no es PDF
- **DADO** (GIVEN) el servicio de prueba
- **CUANDO** (WHEN) se suben los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00`
- **ENTONCES** (THEN) el resultado es `Rejected` con código `NOT_A_PDF` y el repositorio en memoria está vacío

#### Scenario: Fallo del LLM y nuevo intento
- **DADO** (GIVEN) el servicio de prueba con un clasificador falso que lanza `ExtractionFailedException` con motivo
  `NOT_CONFIGURED`
- **CUANDO** (WHEN) se sube el PDF de la factura y, después de cambiar los fakes a la factura completa, se sube otra
  vez
- **ENTONCES** (THEN) el primer resultado es `Failed`, con etapa `CLASSIFICATION` y motivo `NOT_CONFIGURED`, y el
  repositorio sigue vacío
- **Y** el segundo resultado es `Created`, y los clasificadores falsos registran en total 2 invocaciones

#### Scenario: Sin clave no se guarda nada
- **DADO** (GIVEN) la aplicación arrancada con `@SpringBootTest`, PostgreSQL de Testcontainers con las tablas vacías,
  la propiedad `docintel.extraction.claude.api-key=` vacía y `base-url` apuntando al servidor HTTP falso
- **CUANDO** (WHEN) se envía el PDF de la factura a `POST /api/documents`
- **ENTONCES** (THEN) la respuesta es 503 con `type` `"urn:docintel:problem:llm-not-configured"`
- **Y** `SELECT count(*) FROM document` es `0`

### Requirement: Sin transacción durante el LLM
Ninguna transacción de base de datos DEBE (MUST) estar abierta mientras el pipeline procesa el PDF o llama al LLM. El
documento DEBE escribirse en una única transacción corta, después del pipeline.

#### Scenario: Clasificación fuera de transacción
- **DADO** (GIVEN) la aplicación arrancada con `@SpringBootTest`, PostgreSQL de Testcontainers con las tablas vacías y
  un clasificador de test `@Primary`, que anota `TransactionSynchronizationManager.isActualTransactionActive()` y
  devuelve `[UNSUPPORTED]` con el motivo `"Contrato"`
- **CUANDO** (WHEN) se envía a `POST /api/documents` un PDF generado de 1 página con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"`
- **ENTONCES** (THEN) la respuesta es 201 y el valor anotado por el clasificador es `false`
- **Y** `SELECT count(*) FROM document` es `1`

### Requirement: Registro del servicio sin datos del documento
`DocumentService` DEBE (MUST) registrar, en español, una línea por documento: `Documento guardado: id=<id>` si es
nuevo o `Documento duplicado: id=<id>` si es un duplicado. NO DEBE registrar el nombre del fichero, el texto de las
páginas, las citas ni los valores extraídos.

#### Scenario: Log de una subida y su duplicado
- **DADO** (GIVEN) el servicio de prueba con la factura completa y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se sube dos veces el PDF de la factura con el nombre `"factura-cliente-secreto.pdf"`
- **ENTONCES** (THEN) la salida capturada contiene `"Documento guardado: id=11111111-1111-1111-1111-111111111111"` y
  `"Documento duplicado: id=11111111-1111-1111-1111-111111111111"`
- **Y** no contiene `"factura-cliente-secreto"`, `"F-2026/001"` ni `"Suministros Levante SL"`

### Requirement: Arquitectura de la persistencia
Solo `com.docintel.document.persistence..` DEBE (MUST) depender de `jakarta.persistence..`,
`org.springframework.data..`, `org.springframework.dao..`, `org.springframework.transaction..` y `org.hibernate..`.
`document.persistence` y `document.api` NO DEBEN depender uno del otro. `DocumentRepository` y `DocumentService`
DEBEN estar en `com.docintel.document`.

#### Scenario: Reglas de arquitectura de la persistencia
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) ninguna clase fuera de `com.docintel.document.persistence..` depende de `jakarta.persistence..`,
  `org.springframework.data..`, `org.springframework.dao..`, `org.springframework.transaction..` ni `org.hibernate..`
- **Y** ninguna clase de `com.docintel.document.persistence..` depende de `com.docintel.document.api..`, y ninguna
  de `com.docintel.document.api..` depende de `com.docintel.document.persistence..`
- **Y** `DocumentRepository` y `DocumentService` están en el paquete `com.docintel.document`

### Requirement: Migración de los documentos ya guardados
`V2__add_document_review.sql` DEBE (MUST) añadir `review_status` y `review_version` a `document` y crear
`review_action`. Los documentos ya guardados DEBEN quedar en la versión 0, con `PENDING` si su `status` es
`NEEDS_REVIEW` y `NOT_REQUIRED` si no. NO DEBE modificar `V1` ni la columna `result`.

#### Scenario: Base de datos con documentos de V1
- **DADO** (GIVEN) un contenedor PostgreSQL propio del test, con solo la migración V1 aplicada y los documentos de un
  fichero SQL fijo, escritos con el formato de V1: la factura completa (`VALID`), la factura con `total` `"180,00"`
  (`NEEDS_REVIEW`), un contrato (`UNSUPPORTED`) y un PDF en blanco (`NEEDS_REVIEW`)
- **CUANDO** (WHEN) arranca el contexto completo de Spring contra ese contenedor
- **ENTONCES** (THEN) sus `review_status` son, respectivamente, `NOT_REQUIRED`, `PENDING`, `NOT_REQUIRED` y `PENDING`, y
  todos tienen `review_version` `0`
- **Y** `md5(result::text)` de cada fila es igual que antes de migrar
- **Y** `GET /api/documents/{id}` responde 200 para los cuatro, y corregir `total` a `"181.50"` en la segunda responde
  200 con `review.validation.decision` `"VALID"`

### Requirement: Acciones de revisión guardadas
Guardar una acción DEBE (MUST) actualizar `review_status` y `review_version` de `document` e insertar una fila en
`review_action`, en una sola transacción y solo si la versión guardada es la esperada; si no lo es, DEBE lanzar
`ReviewVersionConflictException` sin escribir nada. NO DEBE modificar `document.result`. Leer la revisión DEBE devolver
las mismas acciones, en orden de versión.

#### Scenario: Ida y vuelta de las acciones
- **DADO** (GIVEN) el repositorio de prueba con la factura completa guardada y el valor de `md5(result::text)`
- **CUANDO** (WHEN) se guardan una corrección con un `SET` de `dueDate` de `"2026-12-27"` a `null`, un `ADD` de `lines` y
  un `REMOVE` de `lines[2]` con la entrada borrada `{description: "Portes", quantity: null, unitPrice: null, amount:
  null}`, y después un rechazo con el motivo `"Duplicada"`
- **ENTONCES** (THEN) al leer la revisión, el historial es igual (`equals`) a las dos acciones guardadas, el estado es
  `REJECTED` y la versión es `2`
- **Y** `review_action` tiene 2 filas: la primera con `changes` de 3 elementos y la segunda con `changes` `NULL`
- **Y** `md5(result::text)` no ha cambiado

#### Scenario: Dos acciones simultáneas
- **DADO** (GIVEN) el repositorio de prueba con la factura completa guardada, en la versión `0`, y una tercera conexión que
  tiene bloqueada su fila con `SELECT … FOR UPDATE`
- **CUANDO** (WHEN) dos hilos guardan una aprobación y un rechazo, los dos con la versión esperada `0`; y, cuando
  `pg_stat_activity` muestra dos sesiones con `wait_event_type` `Lock`, la tercera conexión termina su transacción
- **ENTONCES** (THEN) un hilo termina bien y el otro lanza `ReviewVersionConflictException`
- **Y** `review_version` es `1`, `review_action` tiene 1 fila y `review_status` corresponde a su tipo

### Requirement: Llamadas al LLM en la lista
Cada documento de la lista DEBE (MUST) llevar la etapa, el proveedor y el modelo de sus filas de `llm_call`, en orden de
`position`, o una lista vacía si no tiene ninguna. Las llamadas NO DEBEN alterar la página ni el total. Una página DEBE
leerse con 3 sentencias SQL como máximo, sea cual sea su tamaño.

#### Scenario: Páginas, modelos y número de consultas
- **DADO** (GIVEN) el repositorio de prueba, el registro de las sentencias SQL y tres documentos, guardados en este orden:
  - un PDF en blanco, sin llamadas, con el id `22222222-2222-2222-2222-222222222222`;
  - un contrato `[UNSUPPORTED]`, con el id `11111111-1111-1111-1111-111111111111` y los metadatos de clasificación, pero
    con el modelo `claude-haiku-4-5`, que no es el configurado;
  - la factura completa, con sus dos llamadas y el id `99999999-9999-9999-9999-999999999999`
- **Y** los dos primeros creados en `2026-12-02T10:00:00Z` y la factura en `2026-12-03T10:00:00Z`
- **CUANDO** (WHEN) se piden, sin filtro, las páginas 0, 1 y 2 con tamaño 2, y después la página 0 con tamaño 1
- **ENTONCES** (THEN) con tamaño 2, la página 0 tiene la factura y el contrato, en ese orden, la página 1 el PDF en blanco
  y la página 2 está vacía, y las tres dan un total de `3`
- **Y** las llamadas son, en orden:
  - en la factura, `(CLASSIFICATION, anthropic, claude-haiku-5-5)` y `(EXTRACTION, anthropic, claude-opus-5-5)`;
  - en el contrato, `(CLASSIFICATION, anthropic, claude-haiku-4-5)`;
  - en el PDF en blanco, ninguna: una lista vacía
- **Y** la página 0 ejecuta exactamente 3 sentencias con tamaño 2 y otras 3 con tamaño 1, y solo una de cada 3 nombra
  `llm_call`

### Requirement: Lista y PDF sin leer el resultado
La lista de documentos DEBE (MUST) ordenarse por `created_at` descendente y, a igualdad, por `id` ascendente, con un
filtro opcional por `review_status`, la página pedida y el total de documentos que cumplen el filtro. NO DEBE leer la
columna `result` ni la tabla `document_content`. Leer el PDF de un documento DEBE devolver sus bytes exactos y su nombre
original, sin leer `result`.

#### Scenario: Consultas sin el resultado
- **DADO** (GIVEN) el repositorio de prueba con la factura completa y un PDF en blanco guardados, y el registro de las
  sentencias SQL
- **CUANDO** (WHEN) se pide la lista con el filtro `PENDING` y después el PDF de la factura
- **ENTONCES** (THEN) la lista tiene solo el PDF en blanco, con un total de `1`, y el PDF es igual, byte a byte, al
  guardado
- **Y** ninguna sentencia lee la columna `result`, y ninguna de las de la lista nombra `document_content`
