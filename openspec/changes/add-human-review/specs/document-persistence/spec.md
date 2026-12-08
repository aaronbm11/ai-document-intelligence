## ADDED Requirements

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

## MODIFIED Requirements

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
