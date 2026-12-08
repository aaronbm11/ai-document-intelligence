# Diseño: add-human-review

## Contexto

`document` guarda cada resultado en `document.result` (`jsonb`, formato v1) y es la capa superior: ningún módulo
depende de él. `review` está vacío. Este cambio añade la revisión sin modificar lo que extrajo el LLM.

## Decisión 1: `document` depende de `review`, y no al revés

La respuesta de un documento tiene que incluir su revisión, así que `document` necesita `review`. Si `review` también
dependiera de `document`, habría un ciclo. Por eso:

- `com.docintel.review` contiene la lógica y el puerto `ReviewRepository`. Solo conoce `extraction` y `validation`.
- `document.persistence` implementa el puerto (`JpaReviewRepository`).
- `document.api` expone las rutas (`ReviewController`) y `document.config` crea el bean `ReviewService`.

Las reglas de ArchUnit actuales siguen valiendo sin cambios: JPA solo en `document.persistence`, web e idiomas solo en
`document.api`, y nadie depende de `document`. Se añade una para `review`.

**Alternativa descartada:** `review.api` y `review.persistence` propios. Obligaría a relajar tres reglas y a crear el
ciclo o un módulo intermedio.

Tipos de `com.docintel.review`:

| Tipo | Contenido |
|---|---|
| `ReviewStatus` | `NOT_REQUIRED`, `PENDING`, `APPROVED`, `REJECTED`; `initial(boolean needsReview)` y `closed()` |
| `ReviewRecord` | Lo que lee el puerto: id, extracción y validación originales (opcionales), texto por página, estado, versión e historial |
| `Review` | Lo que se muestra: estado, versión, extracción y validación actuales (opcionales), `correctedPaths` e historial |
| `ReviewAction` | Versión resultante, `ReviewActionType` (`CORRECTION`, `APPROVAL`, `REJECTION`), nombre, motivo, fecha y cambios aplicados |
| `Change` | Cambio pedido: `op` (`SET`, `ADD`, `REMOVE`), ruta y valor |
| `AppliedChange` | Cambio guardado: `op`, `path`, `previousValue`, `newValue` y `removedEntry` |
| `ReviewResult` | `Applied(Review)`, `NotFound`, `Closed`, `WithoutExtraction`, `VersionConflict` o `Invalid(errors)` |
| `ReviewError` | `field` y `ReviewErrorCode` |
| `ReviewRepository` | `find(id)` y `append(id, expectedVersion, action, newStatus)`, que lanza `ReviewVersionConflictException` |
| `ReviewService` | `find`, `correct`, `approve` y `reject` |

Aplicar cambios a una extracción es trabajo de `review.internal.ExtractionEditor`.

## Decisión 2: dos estados separados

`status` (procesado) dice qué concluyó el sistema y no cambia nunca. `review.status` dice qué ha hecho la persona.

| Estado de revisión | Cuándo | Qué se puede hacer |
|---|---|---|
| `NOT_REQUIRED` | Inicial si `status` es `VALID` o `UNSUPPORTED` | Con extracción: todo. Sin ella: rechazar |
| `PENDING` | Inicial si `status` es `NEEDS_REVIEW`, o al dejar un error con una corrección | Con extracción: todo. Sin ella: rechazar |
| `APPROVED`, `REJECTED` | Tras aprobar o rechazar | Nada: 409 |

- **Pendiente** es exactamente `review.status = PENDING`.
- **Una corrección que quita todos los errores no cierra el documento.** Sigue `PENDING` hasta que alguien lo apruebe o
  lo rechace: corregir y dar por bueno son decisiones distintas.
- **Corregir un `VALID` sin introducir errores lo deja en `NOT_REQUIRED`**, porque su revisión es opcional. Si la
  corrección introduce un error, pasa a `PENDING`: si no, el error quedaría aceptado en silencio.
- **`UNSUPPORTED` no es pendiente.** El clasificador lo descartó sin dudas y no hay nada que corregir. Se puede
  encontrar en la lista general y rechazar.

## Decisión 3: los datos actuales se calculan, no se guardan

Se guardan el original y la lista de acciones. Los datos actuales salen de aplicar las correcciones, en orden, sobre el
original. Si hay alguna, la validación se vuelve a calcular; si no hay ninguna, se usa la guardada.

- **A favor:** una sola fuente de verdad, el original intacto por construcción y nada que sincronizar.
- **En contra:** si un cambio futuro modifica las reglas de validación, un documento corregido y ya aprobado puede
  mostrar hallazgos distintos. Se acepta: el motivo, el estado y los cambios guardados no varían.
- **Alternativa descartada:** guardar otro `jsonb` con los datos actuales. Duplica datos y exige un segundo formato.

## Decisión 4: cómo se representa un valor corregido

Un campo corregido es un `ExtractedField` con valor y con `page` y `quote` a `null`, y su ruta está en
`correctedPaths`. No se inventa una cita: la regla `{ value, page, quote }` de CLAUDE.md es para lo que extrae el
modelo.

- **`SIN_RESPALDO`:** `InvoiceValidator` y `DeliveryNoteValidator` ganan un `validate` con un tercer argumento, el
  conjunto de rutas corregidas, que la regla de las citas se salta. El `validate` de dos argumentos sigue igual.
- **`FORMATO_INVALIDO`:** `SET` quita de los datos actuales la incidencia de esa ruta y la de cualquier ruta que la
  contenga (`lines[1].amount` quita también las de `lines[1]` y `lines`). `ADD` quita la de su lista. Sin esto, una
  incidencia en `lines` no tendría arreglo.
- **Vaciar un campo puede convertir un error en un aviso.** Con `lines[0].amount` a `null`, `SUMA_LINEAS_INCOHERENTE`
  (`ERROR`) pasa a `REGLA_NO_EVALUABLE` (`WARNING`), y el documento se puede aprobar sin motivo. Se acepta: es la misma
  regla que para un dato que falta en el papel, y el historial conserva el valor borrado y el nombre.
- **Las demás reglas se aplican igual:** un NIF corregido sigue teniendo que ser válido.
- **Confirmar un valor** es hacer `SET` con el mismo valor: la persona lo da por bueno y deja de necesitar cita. Tiene un
  límite: un texto extraído con saltos de línea en medio o de más de 500 caracteres no se puede enviar idéntico. Hay que
  escribirlo en una línea o más corto, o aprobar con un motivo.

## Decisión 5: cambios `SET`, `ADD` y `REMOVE`

```json
{
  "version": 0,
  "reviewer": "Ana López",
  "changes": [
    { "op": "SET", "path": "total", "value": "181.50" },
    { "op": "SET", "path": "dueDate", "value": null },
    { "op": "ADD", "path": "lines" },
    { "op": "SET", "path": "lines[2].amount", "value": "10.00" },
    { "op": "REMOVE", "path": "lines[0]" }
  ]
}
```

- Se aplican en orden, cada uno sobre el resultado del anterior. `ADD` crea una entrada vacía al final. `REMOVE` borra
  una entrada con sus incidencias de formato y sus rutas corregidas, y las siguientes bajan un puesto con las suyas. Si
  las rutas de la entrada borrada se quedaran, la que ocupa su lugar heredaría el permiso para no tener cita.
- Las rutas se comparan por nombre de lista e índice numérico, nunca por prefijo de texto: `lines[1]` no es `lines[10]`.
- Se pueden añadir y borrar entradas en `lines` y `taxBreakdown`. Sin eso, `SIN_LINEAS` y una línea inventada por el
  modelo no tendrían arreglo.
- `value` siempre es una cadena o `null`, también en `packageCount` (`"3"`) y `receiptSignaturePresent` (`"true"`). Así
  los importes no pasan nunca por coma flotante.
- Para un `SET`, `value` ausente no es lo mismo que `null`: ausente es un error 400. Un campo olvidado en el JSON no
  puede borrar un dato. El DTO lo recibe como `JsonNode` para distinguirlos. En `ADD` y `REMOVE`, `value` no se admite.

Los formatos están en el requisito «Formato de los valores corregidos» de `document-review`.

No se reutilizan los parsers de `extraction.internal`: son internos de otro módulo y aceptan formatos ambiguos del
papel (`1.250,50`), que aquí no hacen falta.

**Texto permitido** en valores, nombre y motivo: sin las categorías Unicode `Cc`, `Cf`, `Cs`, `Zl` ni `Zp`. PostgreSQL
rechaza `U+0000`, y los controles bidireccionales permiten mostrar un texto distinto del real. Las longitudes se cuentan en
puntos de código. Un texto se comprueba en este orden: quitar los espacios exteriores, vacío, caracteres, longitud y
formato. Por eso un salto de línea al final se quita sin error, y uno en medio da `INVALID_CHARACTERS`.

**`removedEntry`** guarda lo que tenía una entrada borrada: un mapa de nombre de campo a valor canónico o `null`. Es
`null` en `SET` y `ADD`. Como admite valores `null`, la copia inmutable se hace con
`Collections.unmodifiableMap(new LinkedHashMap<>(…))`: `Map.copyOf` falla con nulos.

## Decisión 6: versión en el cuerpo, no `If-Match`

Cada acción lleva en el cuerpo la `version` que se estaba viendo. La versión es el número de acciones hechas (empieza en
0). Si no coincide, 409 `version-conflict`.

**Alternativa descartada:** `ETag` e `If-Match`. Es más estándar, pero el cuerpo cambia con el idioma, haría falta tratar
también 412 y 428, y es más incómodo con `curl` y en el frontend.

`append` hace dos pasos en una transacción corta:

1. `UPDATE document SET review_status = …, review_version = :expected + 1 WHERE id = :id AND review_version = :expected`.
   Si no actualiza ninguna fila, lanza `ReviewVersionConflictException`.
2. Inserta la fila de `review_action` con esa versión.

El `UPDATE` bloquea la fila, así que dos peticiones simultáneas se ponen en cola y la segunda no actualiza nada. Como el
conflicto se detecta antes del `INSERT`, PostgreSQL no llega a escribir una fila rechazada (con el nombre y el motivo)
en el log.

`find` lee la fila del documento y después solo las acciones con `version <= review_version` de esa fila. Así, una
acción guardada entre las dos consultas no mezcla dos estados.

## Decisión 7: migración `V2__add_document_review.sql`

```sql
ALTER TABLE document ADD COLUMN review_status varchar(20) NULL;
ALTER TABLE document ADD COLUMN review_version int NOT NULL DEFAULT 0;
UPDATE document SET review_status = CASE WHEN status = 'NEEDS_REVIEW' THEN 'PENDING' ELSE 'NOT_REQUIRED' END;
ALTER TABLE document ALTER COLUMN review_status SET NOT NULL;
ALTER TABLE document ADD CONSTRAINT ck_document_review_status
    CHECK (review_status IN ('NOT_REQUIRED', 'PENDING', 'APPROVED', 'REJECTED'));

CREATE TABLE review_action (
    document_id uuid        NOT NULL,
    version     int         NOT NULL,
    type        varchar(20) NOT NULL,
    reviewer    text        NOT NULL,
    reason      text        NULL,
    created_at  timestamptz NOT NULL,
    changes     jsonb       NULL,
    CONSTRAINT pk_review_action PRIMARY KEY (document_id, version),
    CONSTRAINT fk_review_action_document FOREIGN KEY (document_id) REFERENCES document (id) ON DELETE CASCADE,
    CONSTRAINT ck_review_action_type CHECK (type IN ('CORRECTION', 'APPROVAL', 'REJECTION')),
    CONSTRAINT ck_review_action_changes CHECK ((type = 'CORRECTION') = (changes IS NOT NULL))
);
```

- El estado y la versión van en `document` para filtrar y paginar sin `JOIN` y sin leer el `jsonb`.
- `changes` es una lista de `AppliedChange` con sus cinco claves siempre presentes. La lee un `JsonMapper` propio y
  estricto, como el de `ResultJsonCodec`.
- `save` fija el estado inicial con `ReviewStatus.initial(status == NEEDS_REVIEW)`. `review_status` no tiene valor por
  defecto en la base de datos: uno fijo sería falso para parte de los documentos.
- **No hay vuelta atrás sin copia.** Después de `V2`, la imagen anterior no puede guardar documentos, porque no rellena
  `review_status`. El README explica cómo hacer una copia con `pg_dump` antes de actualizar.
- No se crea ningún índice: la demo local tiene pocos documentos.

## Decisión 8: API

| Ruta | Cuerpo | Éxito |
|---|---|---|
| `GET /api/documents?reviewStatus=&page=&size=` | — | 200 con la página |
| `GET /api/documents/{id}/content` | — | 200 con el PDF |
| `POST /api/documents/{id}/review/corrections` | `version`, `reviewer`, `changes` | 200 con el documento |
| `POST /api/documents/{id}/review/approval` | `version`, `reviewer`, `reason` | 200 con el documento |
| `POST /api/documents/{id}/review/rejection` | `version`, `reviewer`, `reason` | 200 con el documento |

**Campo `review`**, el último del cuerpo de un documento:

```json
"review": {
  "status": "PENDING",
  "version": 1,
  "correctedPaths": ["total"],
  "extraction": { "type": "INVOICE", "fields": { "…": "…" }, "formatIssues": [] },
  "validation": { "decision": "VALID", "findings": [] },
  "history": [
    {
      "version": 1, "type": "CORRECTION", "reviewer": "Ana López", "reason": null,
      "createdAt": "2026-12-09T09:30:00.123456Z",
      "changes": [
        { "op": "SET", "path": "total", "previousValue": "180.00", "newValue": "181.50", "removedEntry": null }
      ]
    }
  ]
}
```

`extraction` y `validation` de primer nivel siguen siendo los originales. Los de `review` son los actuales y están
siempre que haya extracción, aunque no haya correcciones, para que el frontend lea siempre del mismo sitio. `changes` es
`[]` en aprobaciones y rechazos.

**Elemento de la lista:**

```json
{
  "id": "99999999-9999-9999-9999-999999999999",
  "fileName": "factura.pdf",
  "createdAt": "2026-12-03T10:00:00Z",
  "pageCount": 1,
  "status": "VALID",
  "outcome": "EXTRACTED",
  "documentType": "INVOICE",
  "reviewStatus": "NOT_REQUIRED",
  "llm": {
    "calls": [
      { "stage": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5" },
      { "stage": "EXTRACTION", "provider": "anthropic", "model": "claude-opus-5-5" }
    ]
  }
}
```

`llm.calls` está en el mismo sitio y con los mismos nombres que en el detalle, para que el frontend lo lea igual. Es una
lista porque la clasificación y la extracción pueden usar modelos distintos. Los tokens, la latencia, el coste y la versión
del prompt siguen solo en el detalle.

**Consultas de la lista**, en una transacción de solo lectura:

1. Las filas de `document` de la página, con el filtro, el orden y el límite, sin `JOIN`.
2. El total de documentos que cumplen el filtro. Spring Data se la ahorra si puede deducirlo.
3. Las llamadas de esos ids: `SELECT … FROM llm_call WHERE document_id IN (…) ORDER BY document_id, position`, solo con las
   columnas que hacen falta. Se agrupan por documento en Java. Si la página está vacía, no se ejecuta.

Son 3 sentencias como máximo, con 1 documento o con 100. Un `JOIN` con `llm_call` daría dos filas por factura, y el límite
contaría filas en vez de documentos; una consulta por documento sería un N+1. No hace falta migración: `llm_call` existe
desde V1, con el modelo exacto de cada llamada, y `uk_llm_call_document_position` ya sirve de índice.

La página es `{ items, page, size, totalItems }`. El orden es fijo: `created_at` descendente y, a
igualdad, `id` ascendente. El repositorio en memoria compara los ids como texto, porque `UUID.compareTo` de Java no
ordena igual que PostgreSQL.

**Errores nuevos:**

| `type` | HTTP | `title` / `detail` (es) | `title` / `detail` (en) |
|---|---|---|---|
| `invalid-json` | 400 | Cuerpo no válido / El cuerpo debe ser un JSON con los campos y tipos de esta operación. | Invalid body / The body must be JSON with the fields and types of this operation. |
| `invalid-parameter` | 400 | Parámetro no válido / Revisa reviewStatus (NOT_REQUIRED, PENDING, APPROVED o REJECTED), page (de 0 a 100000) y size (de 1 a 100). | Invalid parameter / Check reviewStatus (NOT_REQUIRED, PENDING, APPROVED or REJECTED), page (0 to 100000) and size (1 to 100). |
| `json-required` | 415 | El cuerpo debe ser JSON / La petición debe enviarse como application/json. | The body must be JSON / The request must be sent as application/json. |
| `review-closed` | 409 | Revisión cerrada / El documento ya está aprobado o rechazado y no admite más cambios. | Review closed / The document is already approved or rejected and cannot be changed. |
| `document-without-extraction` | 409 | Documento sin datos extraídos / El documento no tiene datos extraídos: solo se puede rechazar. | Document without extracted data / The document has no extracted data: it can only be rejected. |
| `version-conflict` | 409 | El documento ha cambiado / Otra persona ha revisado el documento entretanto. Vuelve a cargarlo antes de continuar. | The document has changed / Someone else reviewed the document in the meantime. Reload it before continuing. |
| `invalid-review` | 422 | Revisión no válida / La revisión no se ha guardado. Los datos que hay que corregir están en errors. | Invalid review / The review was not saved. The data to fix is listed in errors. |

`invalid-review` lleva la extensión `errors`: una lista de `{ field, code, message }`, con `field` como `reviewer`,
`reason`, `changes`, `changes[1].path` o `changes[1].value`. No repite los valores enviados. Los mensajes están en las
claves `review-error.<CODE>`:

| Código | es | en |
|---|---|---|
| `REQUIRED` | Falta este dato. | This value is required. |
| `TOO_LONG` | El texto es demasiado largo. | The text is too long. |
| `TOO_MANY` | Hay demasiados cambios en la petición. | There are too many changes in the request. |
| `INVALID_CHARACTERS` | El texto contiene caracteres no permitidos. | The text contains characters that are not allowed. |
| `UNKNOWN_PATH` | La ruta no existe en este documento. | The path does not exist in this document. |
| `INVALID_FORMAT` | Formato no válido. Usa 180.00 para números, 2026-11-27 para fechas, EUR para monedas y B12345674 para NIF. | Invalid format. Use 180.00 for numbers, 2026-11-27 for dates, EUR for currencies and B12345674 for tax IDs. |

**Orden de las comprobaciones** (se responde con la primera que falla):

1. El cuerpo es JSON (415) y tiene la forma del requisito «Forma del cuerpo de la revisión» (400). Que falte `reviewer` o
   `reason` no es un error de forma: va en el paso 6.
2. El documento existe: 404.
3. La revisión no está cerrada: 409 `review-closed`.
4. Hay extracción, salvo al rechazar: 409 `document-without-extraction`.
5. La versión es la actual: 409 `version-conflict`.
6. Nombre, motivo y cambios: 422 con todos los errores a la vez.

Un cambio no válido no se aplica al comprobar los siguientes, así que un `ADD` fallido puede provocar más errores en los
cambios que dependían de él.

**Dónde se valida cada cosa:**

- **Al leer el JSON.** El Jackson de la API es permisivo: lee `"0"` y `0.9` como `0`, lo que se saltaría el control de
  versiones, y `123` como texto. Los DTO de revisión implementan la interfaz marcadora `ReviewRequest`, y un
  `JacksonJsonHttpMessageConverter` propio los lee con un `JsonMapper` estricto. `canRead` solo acepta ese tipo y
  `canWrite` devuelve siempre `false`, así que el resto de la API y todas las respuestas usan el Jackson de siempre. Se
  registra con `addCustomConverter` en `ApiWebConfiguration`. Configuración del mapper:
  - activados `FAIL_ON_UNKNOWN_PROPERTIES`, `FAIL_ON_TRAILING_TOKENS`, `FAIL_ON_NUMBERS_FOR_ENUMS` y
    `STRICT_DUPLICATE_DETECTION`;
  - desactivados `ACCEPT_FLOAT_AS_INT` y `ALLOW_COERCION_OF_SCALARS`;
  - `LogicalType.Textual` con `CoercionAction.Fail` para enteros, decimales y booleanos.
- **Con Bean Validation**, en los mismos DTO y con `@Valid @RequestBody`, lo que no depende del documento:
  - `version` con `@NotNull @PositiveOrZero` y `changes` con `@NotNull`;
  - sus elementos con `@NotNull @Valid`, y `op` y `path` con `@NotNull`;
  - la relación entre `op` y `value`, con un `@AssertTrue`.
- **En `review`**, el nombre, el motivo, las longitudes y los cambios. Dependen del estado del documento (el motivo solo es
  obligatorio si hay errores, y una ruta existe o no según las líneas) o tienen que salir con ellos en la lista `errors`,
  después de los 404 y los 409.

`handleHttpMessageNotReadable` y `handleMethodArgumentNotValid` se sobrescriben y dan el mismo 400 `invalid-json`, sin los
mensajes de Jackson ni los de Hibernate Validator, que repiten los datos enviados. Este montaje se ha probado con Spring
Boot 4.2.0 en un proyecto aparte, con todos los cuerpos de los escenarios.

**415.** `unsupported-media-type` dice que la petición debe ser multipart, que es falso en estas rutas. El manejador
elige `json-required` si la ruta admite `application/json`. Exigir ese tipo también protege de que otra web abierta en
el navegador envíe un formulario a la API local.

## Decisión 9: descarga del PDF

El PDF viene de fuera y el navegador lo va a mostrar:

- `Content-Type: application/pdf` fijo, sin mirar `Accept`.
- `X-Content-Type-Options: nosniff`, para que el navegador no lo interprete como HTML.
- `Content-Disposition: inline` con `filename*` en UTF-8, para poder mostrarlo junto a los datos. Se genera con
  `ContentDisposition` de Spring.

No se añade `Content-Security-Policy: sandbox`, porque impide abrir el visor de PDF de Chrome.

Los pasos del saneado están en el requisito «Nombre saneado del PDF» de `document-api`. El nombre guardado en la base de datos no cambia.

## Decisión 10: logs

Cada acción guardada registra una línea: `Revisión registrada: id=<id>, acción=<tipo>`. Nunca van al log el nombre, el
motivo, las rutas ni los valores. Los errores 4xx de la revisión no se registran.

## Decisión 11: puerto propio en la prueba de humo

Hoy la prueba de humo necesita libre el puerto 8080, el mismo de la demo, y obliga a pararla. Ahora usa el 18080 con un
segundo fichero, `scripts/smoke/compose.smoke.yaml`:

```yaml
services:
  backend:
    ports: !override
      - "127.0.0.1:18080:8080"
```

- `!override` sustituye la lista de puertos. Sin él, Compose publicaría los dos.
- `compose.yaml` no cambia. La función `compose` del script pasa los dos ficheros con `-f`, además de
  `-p docintel-smoke` y `--env-file`, en todas las llamadas.
- La única llamada fuera de esa función comprueba que falta `POSTGRES_PASSWORD`: solo lee `compose.yaml` con `config` y no
  arranca nada. Sigue igual.
- SnakeYAML no conoce `!override`: el test lee ese fichero con un constructor propio para esa etiqueta o como texto.

**Alternativa descartada:** una variable para el puerto en `compose.yaml`. Cambiaría el fichero de la demo, y un error en
`.env` podría publicar el puerto fuera de `127.0.0.1`.

## Riesgos

- **El nombre no prueba nada.** Está documentado en la propuesta, la spec y el README.
- **`ExtractionEditor` recorre records por reflexión**, como ya hace `FieldPaths`. Un test comprueba que admite todas las
  hojas de los dos tipos, para que un campo nuevo no quede fuera.
- **Un cambio en el significado de una operación** alteraría documentos ya corregidos, porque los datos se recalculan.
  Los tests de ida y vuelta fijan ese significado.
