## ADDED Requirements

### Requirement: Revisión en la respuesta de un documento
Toda respuesta con un documento DEBE (MUST) incluir, como último campo, `review`, con `status`, `version`,
`correctedPaths`, `extraction` y `validation` actuales (`null` sin extracción) e `history`. Los demás campos DEBEN seguir
mostrando los datos originales. En los escenarios de `document-api`, la API de prueba usa además un `ReviewService` con
un repositorio en memoria sobre los mismos documentos y el reloj fijo de `document-review`.

#### Scenario: Documento sin revisar
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía el PDF de la factura
- **ENTONCES** (THEN) `review` tiene exactamente las claves `status` `"NOT_REQUIRED"`, `version` `0`, `correctedPaths`
  `[]`, `extraction` y `validation` iguales a las de primer nivel, e `history` `[]`

#### Scenario: Documento sin extracción
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía un PDF generado de 2 páginas en blanco
- **ENTONCES** (THEN) `review` es exactamente `{"status": "PENDING", "version": 0, "correctedPaths": [], "extraction":
  null, "validation": null, "history": []}`

#### Scenario: Volver a subir un documento revisado
- **DADO** (GIVEN) la API de prueba con la factura completa, con el PDF de la factura subido, `currency` corregido a
  `"EUR"` y el documento aprobado
- **CUANDO** (WHEN) se envía otra vez el mismo PDF
- **ENTONCES** (THEN) la respuesta es 200 con el mismo `id`, `review.status` `"APPROVED"`, `review.version` `2` y
  `review.extraction.fields.currency.value` `"EUR"`
- **Y** el clasificador falso y el extractor falso registran 1 invocación cada uno

### Requirement: Rutas de revisión
`POST /api/documents/{id}/review/corrections`, `…/review/approval` y `…/review/rejection` DEBEN (MUST) aceptar
`application/json` con `version`, `reviewer` y, según la ruta, `changes` o `reason`. Si la acción se aplica, DEBEN
responder 200 con el documento completo, igual que su `GET`. NO DEBEN llamar al LLM.

#### Scenario: Corregir el total
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total`
  `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`, ya subida
- **CUANDO** (WHEN) se envía a `…/review/corrections` `{"version": 0, "reviewer": "Ana López", "changes": [{"op": "SET",
  "path": "total", "value": "181.50"}]}`
- **ENTONCES** (THEN) la respuesta es 200 con:
  - `status` `"NEEDS_REVIEW"` y `extraction.fields.total` `{"value": "180.00", "page": 1, "quote": "TOTAL 181,50"}`;
  - `review.status` `"PENDING"`, `review.version` `1` y `review.correctedPaths` `["total"]`;
  - `review.extraction.fields.total` `{"value": "181.50", "page": null, "quote": null}`;
  - `review.validation` `{"decision": "VALID", "findings": []}`;
  - `review.history` `[{"version": 1, "type": "CORRECTION", "reviewer": "Ana López", "reason": null, "createdAt":
    "2026-12-09T09:30:00.123456Z", "changes": [{"op": "SET", "path": "total", "previousValue": "180.00", "newValue":
    "181.50", "removedEntry": null}]}]`
- **Y** `GET /api/documents/{id}` devuelve un cuerpo igual en comparación JSON estricta

#### Scenario: Vaciar, añadir y borrar en una petición
- **DADO** (GIVEN) la API de prueba con la factura completa, ya subida, pero con `dueDate`
  `{ value: "27/12/2026", page: 1, quote: "Fecha: 27/11/2026" }` y una tercera línea con `description`
  `{ value: "Portes", page: 1, quote: "Tornillos M6" }` y los demás campos ausentes
- **CUANDO** (WHEN) se envía a `…/review/corrections` `{"version": 0, "reviewer": "Ana López", "changes": [{"op": "SET",
  "path": "dueDate", "value": null}, {"op": "ADD", "path": "lines"}, {"op": "REMOVE", "path": "lines[2]"}]}`
- **ENTONCES** (THEN) la respuesta es 200 con `review.version` `1` y `review.correctedPaths` `["dueDate"]`
- **Y** `review.extraction.fields.dueDate` es `{"value": null, "page": null, "quote": null}`, y
  `review.extraction.fields.lines` tiene 3 elementos, el último con todos los campos ausentes
- **Y** `review.history[0].changes` es, en comparación JSON estricta:
  - `{"op": "SET", "path": "dueDate", "previousValue": "2026-12-27", "newValue": null, "removedEntry": null}`;
  - `{"op": "ADD", "path": "lines", "previousValue": null, "newValue": null, "removedEntry": null}`;
  - `{"op": "REMOVE", "path": "lines[2]", "previousValue": null, "newValue": null, "removedEntry": {"description":
    "Portes", "quantity": null, "unitPrice": null, "amount": null}}`

#### Scenario: Revisión completa sin llamar al LLM
- **DADO** (GIVEN) la aplicación del escenario «Factura de principio a fin», justo después de su primera subida
- **CUANDO** (WHEN) se envían por la API, en orden:
  1. una corrección de `total` a `"180.00"` con la versión `0`;
  2. una aprobación sin motivo con la versión `1`;
  3. la misma aprobación con el motivo `"El papel está mal sumado"`
- **ENTONCES** (THEN) las respuestas son 200 con `review.status` `"PENDING"`, 422 y 200 con `review.status` `"APPROVED"`
- **Y** el servidor falso sigue con 2 peticiones recibidas y `review_action` tiene 2 filas

### Requirement: Errores de la revisión
Las rutas de revisión DEBEN (MUST) responder con el primero de estos errores, en este orden: 415 `json-required`, 400
`invalid-json`, 404 `document-not-found`, 409 `review-closed`, 409 `document-without-extraction`, 409 `version-conflict` y
422 `invalid-review`. Este último DEBE añadir `errors`, con todos los errores y el `field`, el `code` y el `message` de
cada uno, en el idioma de la respuesta. Ningún error DEBE repetir los datos enviados.

#### Scenario: Errores por campo en los dos idiomas
- **DADO** (GIVEN) la API de prueba con la factura completa, ya subida
- **CUANDO** (WHEN) se envía a `…/review/corrections`, sin `Accept-Language` y con `Accept-Language: en`,
  `{"version": 0, "reviewer": " ", "changes": [{"op": "SET", "path": "total", "value": "987,65"}, {"op": "SET", "path":
  "totales", "value": "1"}]}`
- **ENTONCES** (THEN) las dos respuestas son 422 con `type` `"urn:docintel:problem:invalid-review"`, y `errors` tiene, en
  orden, `reviewer` `REQUIRED`, `changes[0].value` `INVALID_FORMAT` y `changes[1].path` `UNKNOWN_PATH`
- **Y** los `message` primero y tercero son `"Falta este dato."` y `"La ruta no existe en este documento."` en español, y
  `"This value is required."` y `"The path does not exist in this document."` en inglés
- **Y** ningún cuerpo contiene `"987,65"` ni `"totales"`

#### Scenario: Conflictos
- **DADO** (GIVEN) la API de prueba con una factura completa en la versión `0`, otro documento en blanco en la versión
  `0` y un tercero, un contrato, ya rechazado
- **CUANDO** (WHEN) se aprueba la factura con la versión `3`, el documento en blanco con la versión `0` y el contrato con
  la versión `0`
- **ENTONCES** (THEN) las tres respuestas son 409, con `type` `"urn:docintel:problem:version-conflict"`,
  `"urn:docintel:problem:document-without-extraction"` y `"urn:docintel:problem:review-closed"`
- **Y** los `title` y `detail` son los de la tabla de errores de la decisión 8 del diseño de `add-human-review`

#### Scenario: Cuerpo que no es JSON y documento inexistente
- **DADO** (GIVEN) la API de prueba sin ningún documento
- **CUANDO** (WHEN) se envía a `POST /api/documents/3f2b8c1e-0000-4000-8000-000000000000/review/approval` el texto
  `version=0` como `text/plain`, y después `{"version": 0, "reviewer": "Ana López"}` como `application/json` a esa ruta y
  a `POST /api/documents/abc/review/approval`
- **ENTONCES** (THEN) la primera respuesta es 415 con `type` `"urn:docintel:problem:json-required"` y `detail`
  `"La petición debe enviarse como application/json."`
- **Y** las otras dos son 404 con `type` `"urn:docintel:problem:document-not-found"`

#### Scenario: Prioridad entre errores
- **DADO** (GIVEN) la API de prueba con una factura completa en la versión `1`, con `currency` corregido a `"EUR"`, y un
  documento en blanco en la versión `0`
- **CUANDO** (WHEN) se envía a `…/review/approval`, por separado:
  - `{"version": 0` a un id inexistente;
  - `{"version": 3, "reviewer": ""}` al documento en blanco;
  - `{"version": 0, "reviewer": ""}` a la factura
- **ENTONCES** (THEN) las respuestas son 400 `invalid-json`, 409 `document-without-extraction` y 409 `version-conflict`

### Requirement: Forma del cuerpo de la revisión
El cuerpo DEBE (MUST) ser un objeto JSON con las claves de su ruta, sin claves desconocidas ni repetidas y sin convertir
tipos. `version` es un entero mayor o igual que 0 y `changes`, una lista de objetos con `op` y `path`; las dos son
obligatorias donde se usan. `value` es obligatorio en `SET`, como cadena o `null`, y no se admite en `ADD` ni `REMOVE`. Lo
contrario DEBE dar 400 `invalid-json` sin cambiar nada. Que falte `reviewer` o `reason` NO DEBE dar 400.

#### Scenario: Version, nombre y cuerpo con otra forma
- **DADO** (GIVEN) la API de prueba con la factura completa, ya subida, y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se envía a `…/review/corrections` un cuerpo válido, con el nombre `"Ana Secreta"`, cambiado, por
  separado, así:
  - sin `version`, y con `version` `null`, `"0"`, `0.9` y `-1`;
  - con `reviewer` `123`;
  - con la clave desconocida `"reviwer": "Ana Secreta"`;
  - con la clave `version` repetida, con `0` y `0`;
  - sin la llave final;
  - sustituido por `null`
- **ENTONCES** (THEN) todas las respuestas son 400 con `type` `"urn:docintel:problem:invalid-json"` y exactamente las
  claves `type`, `title`, `status`, `detail` e `instance`
- **Y** `GET /api/documents/{id}` sigue con `review.version` `0`
- **Y** ni las respuestas ni la salida capturada contienen `"Ana Secreta"`

#### Scenario: Cambios con otra forma
- **DADO** (GIVEN) la API de prueba con la factura completa, ya subida
- **CUANDO** (WHEN) se envía a `…/review/corrections`, con `version` `0` y `reviewer` `"Ana López"`, por separado:
  - un cuerpo sin `changes`, y `changes` `null`, `{}` y `[null]`;
  - un cambio sin `op`, otro sin `path` y otro con `op` `"DELETE"`;
  - un `SET` de `total` sin `value` y otro con `value` `181.5`, como número;
  - un `ADD` de `lines` con `value` `null` y un `REMOVE` de `lines[0]` con `value` `"x"`
- **ENTONCES** (THEN) todas las respuestas son 400 con `type` `"urn:docintel:problem:invalid-json"`
- **Y** `GET /api/documents/{id}` sigue con `review.version` `0`

### Requirement: Lista de documentos
`GET /api/documents` DEBE (MUST) responder 200 con `items`, `page`, `size` y `totalItems`, en el orden de
`document-persistence`. Admite `reviewStatus` (opcional), `page` (de 0 a 100000, por defecto 0) y `size` (de 1 a 100, por
defecto 20). Otro valor DEBE dar 400 `invalid-parameter`. Cada elemento DEBE llevar solo `id`, `fileName`, `createdAt`,
`pageCount`, `status`, `outcome`, `documentType`, `reviewStatus` y `llm`.

#### Scenario: Documentos pendientes
- **DADO** (GIVEN) la API de prueba, con la factura completa y un PDF de 2 páginas en blanco, `"blanco.pdf"`, ya subidos
- **CUANDO** (WHEN) se pide `GET /api/documents?reviewStatus=PENDING`
- **ENTONCES** (THEN) la respuesta es 200 con `page` `0`, `size` `20`, `totalItems` `1` y un único elemento, igual en
  comparación JSON estricta a `{"id": <id del PDF en blanco>, "fileName": "blanco.pdf", "createdAt":
  "2026-12-02T10:00:00Z", "pageCount": 2, "status": "NEEDS_REVIEW", "outcome": "NO_TEXT", "documentType": null,
  "reviewStatus": "PENDING", "llm": {"calls": []}}`
- **Y** tras rechazar ese documento, la misma petición devuelve `items` `[]` y `totalItems` `0`, y con
  `reviewStatus=REJECTED` lo devuelve

#### Scenario: Página fuera de rango
- **DADO** (GIVEN) la API de prueba con un solo documento
- **CUANDO** (WHEN) se pide `GET /api/documents?page=5&size=100`
- **ENTONCES** (THEN) la respuesta es 200 con `items` `[]`, `page` `5`, `size` `100` y `totalItems` `1`

#### Scenario: Parámetros no válidos
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se pide `GET /api/documents`, por separado, con `reviewStatus=pending`, `reviewStatus=VALID`,
  `reviewStatus=`, `page=-1`, `page=100001`, `page=abc`, `size=0` y `size=101`
- **ENTONCES** (THEN) todas las respuestas son 400 con `type` `"urn:docintel:problem:invalid-parameter"`

### Requirement: Modelos de IA en la lista
Cada elemento de la lista DEBE (MUST) llevar en `llm.calls` las llamadas al LLM que procesaron el documento, en orden, con
solo `stage`, `provider` y `model`, iguales a los de su detalle. Sin llamadas, `llm.calls` DEBE ser `[]`, no `null`. El
modelo DEBE ser el que se guardó al procesar, no el configurado ahora.

#### Scenario: Factura con dos modelos y contrato solo clasificado
- **DADO** (GIVEN) la API de prueba, con la factura completa ya subida y después un contrato, con un clasificador falso que
  devuelve `[UNSUPPORTED]` y los metadatos de clasificación
- **CUANDO** (WHEN) se pide `GET /api/documents`
- **ENTONCES** (THEN) `totalItems` es `2` y, en comparación JSON estricta, el `llm` del elemento con el `id` de cada
  documento es:
  - en la factura, `{"calls": [{"stage": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5"},
    {"stage": "EXTRACTION", "provider": "anthropic", "model": "claude-opus-5-5"}]}`;
  - en el contrato, `{"calls": [{"stage": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5"}]}`

### Requirement: Descarga del PDF
`GET /api/documents/{id}/content` DEBE (MUST) responder 200 con los bytes exactos del PDF, `Content-Type`
`application/pdf`, sea cual sea `Accept`, `X-Content-Type-Options: nosniff` y `Content-Disposition` `inline` con
`filename*` en UTF-8 y el nombre saneado. Un id inexistente o que no es un UUID DEBE dar
404 `document-not-found`.

#### Scenario: PDF de una factura
- **DADO** (GIVEN) la API de prueba con la factura completa, ya subida como `"factura.pdf"`
- **CUANDO** (WHEN) se pide su `/content` sin `Accept` y con `Accept: text/html`
- **ENTONCES** (THEN) las dos respuestas son 200, con un cuerpo igual, byte a byte, al PDF subido, `Content-Type`
  `application/pdf` y `X-Content-Type-Options` `"nosniff"`
- **Y** `Content-Disposition` empieza por `inline` y contiene `filename*=UTF-8''factura.pdf`

#### Scenario: PDF de un documento inexistente
- **DADO** (GIVEN) la API de prueba sin ningún documento
- **CUANDO** (WHEN) se pide el `/content` de `3f2b8c1e-0000-4000-8000-000000000000` y el de `abc`
- **ENTONCES** (THEN) las dos respuestas son 404 con `Content-Type` `application/problem+json` y `type`
  `"urn:docintel:problem:document-not-found"`

### Requirement: Nombre saneado del PDF
El nombre de la descarga DEBE (MUST) salir del nombre original con estos pasos, en orden:

1. dejar lo que va tras la última `/` o `\`;
2. quitar las categorías Unicode `Cc`, `Cf`, `Cs`, `Zl` y `Zp`;
3. cambiar por `_` cada `"`, `<`, `>`, `:`, `|`, `?`, `*`, `;` y `%`;
4. quitar un `.pdf` final, en mayúsculas o minúsculas;
5. quitar espacios y puntos de los extremos y cortar a 100 caracteres;
6. usar `documento` si no queda nada;
7. añadir `.pdf`.

#### Scenario: Nombres peligrosos
- **DADO** (GIVEN) el componente que genera la cabecera `Content-Disposition`
- **CUANDO** (WHEN) recibe, por separado, los nombres `null`, `"..\\..\\factura \"nº 1\".PDF"` (con barras invertidas
  simples y comillas dobles), `"a\r\nSet-Cookie: x=1"`, `"albarán.pdf.exe"`, `"../"` y 300 caracteres `"A"`
- **ENTONCES** (THEN) `filename*` es, respectivamente, `UTF-8''documento.pdf`, `UTF-8''factura%20_n%C2%BA%201_.pdf`,
  `UTF-8''aSet-Cookie_%20x%3D1.pdf`, `UTF-8''albar%C3%A1n.pdf.exe.pdf`, `UTF-8''documento.pdf` y `UTF-8''` seguido de 100
  `A` y `.pdf`
- **Y** ninguna cabecera contiene saltos de línea

### Requirement: Métodos de las rutas de documentos
La ruta `/api/documents/{id}` DEBE (MUST) admitir solo `GET` con respuesta `application/json`. Otro método DEBE dar
405 `method-not-allowed` con `Allow: GET`, y un `Accept` sin `application/json` DEBE dar 406 `not-acceptable`. La
ruta `/api/documents` DEBE admitir solo `GET` y `POST`.

#### Scenario: Método no permitido en un documento
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envían, por separado, `POST /api/documents/3f2b8c1e-0000-4000-8000-000000000000` y
  `DELETE /api/documents/3f2b8c1e-0000-4000-8000-000000000000`
- **ENTONCES** (THEN) las dos respuestas son 405 con `type` `"urn:docintel:problem:method-not-allowed"` y la cabecera
  `Allow` `"GET"`

#### Scenario: Formato no admitido en la consulta
- **DADO** (GIVEN) la API de prueba con la factura completa, después de enviar el PDF de la factura y recibir 201
- **CUANDO** (WHEN) se envía `GET` a la ruta de `Location` con `Accept: application/xml`
- **ENTONCES** (THEN) la respuesta es 406 con `type` `"urn:docintel:problem:not-acceptable"`

#### Scenario: Métodos de la colección
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envían, por separado, `PUT /api/documents` y `GET /api/documents`
- **ENTONCES** (THEN) la primera respuesta es 405 y la cabecera `Allow` tiene exactamente los métodos `GET` y `POST`
- **Y** la segunda es 200

## MODIFIED Requirements

### Requirement: Endpoint de procesamiento de documentos
`POST /api/documents` DEBE (MUST) aceptar `multipart/form-data` con el fichero en la parte `file` y pasar sus bytes y
su nombre original a `DocumentService`. Si el documento es nuevo y el resultado es `Completed`, DEBE responder 201 con
`Content-Type` `application/json`, la cabecera `Location: /api/documents/{id}` y el resultado completo. El primer
campo del cuerpo es `id`, el UUID del documento guardado.

#### Scenario: Factura válida
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía `POST /api/documents` con el PDF de la factura en la parte `file` y el nombre `"factura.pdf"`
- **ENTONCES** (THEN) la respuesta es 201 con `Content-Type` `application/json`
- **Y** `id` es una cadena con formato UUID y la cabecera `Location` es `"/api/documents/" + id`
- **Y** el cuerpo, sin las claves `id` y `review`, es igual en comparación JSON estricta a
  `document-api/invoice-f-2026-001.response.json`, salvo dos campos:
  - `processing.sizeBytes`, que es el tamaño del PDF enviado;
  - `processing.durationMillis`, que es un entero ≥ 0
- **Y** el cuerpo tiene `status` `"VALID"`, `outcome` `"EXTRACTED"`, `documentType` `"INVOICE"`,
  `extraction.fields.total` `{"value": "181.50", "page": 1, "quote": "TOTAL 181,50"}` y
  `llm.totalEstimatedCostUsd` `"0.011925"`

### Requirement: Errores como Problem Details
Las respuestas de error 400, 404, 405, 406, 409, 413, 415, 422, 500 y 502/503/504 DEBEN (MUST) tener `Content-Type`
`application/problem+json` y un cuerpo RFC 9457 con `type` (`urn:docintel:problem:<slug>`), `title` y `detail` fijos
de ese `type` en el idioma de la respuesta, `status` e `instance` igual a la ruta. NO DEBEN contener la clave, texto
del documento, nombres de excepciones ni trazas. Una `MultipartException` DEBE dar 400.

#### Scenario: Falta la parte file
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `POST /api/documents` multipart con una única parte llamada `documento`
- **ENTONCES** (THEN) la respuesta es 400 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:invalid-request"`, `status` `400`, `instance` `"/api/documents"`, `title` `"Petición no válida"` y `detail` `"La petición debe ser multipart/form-data con el fichero PDF en la parte 'file'."`
- **Y** el clasificador falso registra 0 invocaciones

#### Scenario: Multipart mal formado en el servidor real
- **DADO** (GIVEN) la aplicación arrancada en un puerto aleatorio
- **CUANDO** (WHEN) se envía por HTTP `POST http://127.0.0.1:<puerto>/api/documents` con `Content-Type` `multipart/form-data; boundary=XYZ` y el cuerpo `"esto no es multipart"`
- **ENTONCES** (THEN) la respuesta es 400 con `Content-Type` `application/problem+json` y `type` `"urn:docintel:problem:invalid-request"`, no 500

#### Scenario: Petición que no es multipart
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `POST /api/documents` con `Content-Type` `application/json` y el cuerpo `{"file": "factura.pdf"}`
- **ENTONCES** (THEN) la respuesta es 415 con `type` `"urn:docintel:problem:unsupported-media-type"`, `title` `"Tipo de contenido no admitido"` y `detail` `"La petición debe enviarse como multipart/form-data."`

#### Scenario: Ruta inexistente
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `GET /api/inexistente` sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 404 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:not-found"`, `status` `404`, `instance` `"/api/inexistente"`, `title` `"Recurso no encontrado"` y `detail` `"La ruta solicitada no existe."`
- **Y** el cuerpo tiene exactamente las claves `type`, `title`, `status`, `detail` e `instance`

#### Scenario: Método no permitido
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `DELETE /api/documents` sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 405 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:method-not-allowed"`, `instance` `"/api/documents"`, `title` `"Método no permitido"` y `detail` `"El método HTTP no está permitido en esta ruta."`
- **Y** la cabecera `Allow` tiene exactamente los métodos `GET` y `POST`

#### Scenario: Formato de respuesta no admitido sin llamar al LLM
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía el PDF de la factura en la parte `file` con la cabecera `Accept: application/xml` y sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 406 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:not-acceptable"`, `instance` `"/api/documents"`, `title` `"Formato de respuesta no admitido"` y `detail` `"La API solo puede responder con application/json."`
- **Y** el clasificador falso y el extractor falso registran 0 invocaciones

#### Scenario: Ningún error sale con el formato por defecto de Spring
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envían, por separado, `GET /api/inexistente`, `DELETE /api/documents` y el PDF de la factura con `Accept: application/xml`
- **ENTONCES** (THEN) ningún cuerpo tiene `type` `"about:blank"` ni contiene `"Not Found"`, `"Method Not Allowed"`, `"Not Acceptable"`, `"NoResourceFoundException"` ni `"HttpRequestMethodNotSupportedException"`

### Requirement: Extremo a extremo con el servidor falso
Con el contexto completo de Spring, PostgreSQL de Testcontainers, el adaptador apuntando al servidor HTTP falso y
respuestas grabadas, un `POST` DEBE (MUST) producir:

- una petición de clasificación seguida de una de extracción;
- el JSON final con la validación;
- el documento guardado con sus llamadas.

Repetir el `POST` NO DEBE llamar al servidor falso. La respuesta y los logs NO DEBEN contener la clave ni texto del
documento que no esté en una cita.

#### Scenario: Factura de principio a fin
- **DADO** (GIVEN) la aplicación arrancada con `@SpringBootTest` y PostgreSQL de Testcontainers con las tablas vacías,
  con:
  - la clave `sk-ant-test-0000`, `max-retries` `0` y `base-url` del servidor falso;
  - la captura de la salida estándar y de errores;
  - el servidor falso preparado con la respuesta correcta de clasificación de `claude-classification` seguida de la
    respuesta correcta de factura de `claude-extraction`
- **CUANDO** (WHEN) se envía el PDF de la factura a `POST /api/documents` con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) la respuesta es 201 y el cuerpo, sin las claves `id` y `review`, es el de
  `document-api/invoice-f-2026-001.response.json`, salvo `processing.sizeBytes`, `processing.durationMillis`,
  `llm.calls[*].latencyMillis` y `llm.totalLatencyMillis`, que son enteros ≥ 0
- **Y** el servidor falso ha recibido 2 peticiones:
  - la primera con `model` `"claude-haiku-5-5"` y `system` igual a `prompts/classification/v1.md`;
  - la segunda con `model` `"claude-opus-5-5"` y `system` igual a `prompts/invoice/v1.md`
- **Y** `document` tiene 1 fila con ese `id` y `status` `"VALID"`, y `llm_call` tiene 2 filas con `model`
  `"claude-haiku-5-5"` y `"claude-opus-5-5"`, en ese orden de `position`
- **Y** ni el cuerpo ni la salida capturada contienen `"sk-ant-test-0000"` ni `"Concepto"`, y la salida capturada no
  contiene `"F-2026/001"`

#### Scenario: Segunda subida y consulta sin llamar al servidor falso
- **DADO** (GIVEN) la aplicación del escenario «Factura de principio a fin», justo después de su primera subida
- **CUANDO** (WHEN) se envía otra vez el mismo PDF a `POST /api/documents` y después se pide `GET` de la ruta de
  `Location`
- **ENTONCES** (THEN) la segunda subida responde 200 con el mismo `id` y el `GET` responde 200 con un cuerpo igual, en
  comparación JSON estricta, al de la primera respuesta
- **Y** el servidor falso sigue con 2 peticiones recibidas y `document` sigue con 1 fila

### Requirement: Tablas de mensajes es y en
`messages.properties` (es, tabla por defecto) y `messages_en.properties` (en) DEBEN (MUST) estar en UTF-8 y tener
exactamente las mismas claves, ninguna con texto en blanco:

- `problem.<slug>.title` y `problem.<slug>.detail` de los 30 `type`;
- `finding.<CODE>` por cada `FindingCode`;
- `warning.<CODE>` por cada `WarningCode`;
- `review-error.<CODE>` por cada `ReviewErrorCode`.

Las plantillas `finding.*`, `warning.*` y `review-error.*` NO DEBEN contener `'`.

#### Scenario: Mismas claves y ningún texto en blanco
- **DADO** (GIVEN) `messages.properties` y `messages_en.properties` leídos como UTF-8
- **CUANDO** (WHEN) se comparan sus claves
- **ENTONCES** (THEN) los dos conjuntos de claves son iguales y tienen
  2 × 30 + `FindingCode.values().length` + `WarningCode.values().length` + `ReviewErrorCode.values().length`
  elementos (83 hoy)
- **Y** ningún valor de ninguna de las dos tablas está vacío ni formado solo por espacios en blanco

#### Scenario: Una clave por cada type y por cada código
- **DADO** (GIVEN) las dos tablas de mensajes
- **CUANDO** (WHEN) se buscan las claves de los 30 `type` (los 22 de la tabla de textos del diseño de `add-api-i18n`,
  `document-not-found` de la decisión 7 del diseño de `add-persistence-docker` y los 7 de la decisión 8 del diseño de
  `add-human-review`) y de cada valor de `FindingCode`, `WarningCode` y `ReviewErrorCode`
- **ENTONCES** (THEN) cada tabla tiene:
  - `problem.<slug>.title` y `problem.<slug>.detail` para los 30 slugs;
  - `finding.<CODE>` para los 11 códigos de hallazgo;
  - `warning.<CODE>` para los 6 códigos de aviso;
  - `review-error.<CODE>` para los 6 códigos de error de revisión
- **Y** cada `title`, cada `detail` y cada texto de `review-error` son exactamente los de la tabla de textos de su idioma

#### Scenario: Plantillas que conservan sus argumentos
- **DADO** (GIVEN) cada plantilla `finding.<CODE>` y `warning.<CODE>` de las dos tablas, y `argumentCount()` de su
  código
- **CUANDO** (WHEN) se formatea con `MessageFormat` en su idioma y con los argumentos de muestra `"«arg0»"`,
  `"«arg1»"`, … hasta `argumentCount()`
- **ENTONCES** (THEN) el texto resultante contiene literalmente cada argumento de muestra y no contiene `"{"`
- **Y** ninguna plantilla contiene el carácter `'`

#### Scenario: Caracteres no ASCII
- **DADO** (GIVEN) el `MessageSource` de un `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las
  propiedades de `application.properties`
- **CUANDO** (WHEN) se resuelve `problem.file-unreadable.detail` con `es`, y `finding.CUOTA_IVA_INCOHERENTE` con `en`
  y los argumentos `["6.00", "5.0000"]`
- **ENTONCES** (THEN) el primero es exactamente `"El PDF está dañado o no se puede leer."`
- **Y** el segundo es exactamente `"The VAT amount (6.00) does not match base × rate / 100 (5.0000)."`

#### Scenario: Configuración del MessageSource
- **DADO** (GIVEN) un `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las propiedades de
  `application.properties`
- **CUANDO** (WHEN) arranca el contexto
- **ENTONCES** (THEN) las propiedades `spring.messages.encoding`, `spring.messages.fallback-to-system-locale` y
  `spring.messages.always-use-message-format` valen `"UTF-8"`, `"false"` y `"false"`
- **Y** el `MessageSource` resuelve `problem.invalid-request.detail` con `Locale.of("en")` exactamente como
  `"The request must be multipart/form-data with the PDF file in the 'file' part."`, con las comillas simples
  intactas

#### Scenario: El español no depende del idioma del sistema
- **DADO** (GIVEN) el `MessageSource` de un `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las
  propiedades de `application.properties`, y el idioma por defecto de la JVM cambiado a `Locale.ENGLISH` durante el
  test
- **CUANDO** (WHEN) se resuelve `problem.file-unreadable.title` con `Locale.of("es")`
- **ENTONCES** (THEN) el texto es `"PDF ilegible"`, no `"Unreadable PDF"`

### Requirement: Problem Details en inglés
Con idioma `en`, `title` y `detail` DEBEN (MUST) ser los de `messages_en.properties`, y `type`, `status`,
`instance`, las extensiones (`code`, `stage`, `reason`, `retryable`) y las cabeceras `Retry-After` y `Allow` DEBEN
ser idénticos a los de la respuesta en español. Los textos «fijos» de otros requisitos, como «Fichero no procesable»
y «Fallos del proveedor de LLM», son los del idioma de la respuesta.

#### Scenario: Errores de la petición en inglés
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía con `Accept-Language: en`, por separado, un multipart con una única parte `documento` y una petición `application/json`
- **ENTONCES** (THEN) la primera es 400 con `type` `"urn:docintel:problem:invalid-request"`, `title` `"Invalid request"` y `detail` `"The request must be multipart/form-data with the PDF file in the 'file' part."`
- **Y** la segunda es 415 con `title` `"Unsupported content type"` y `detail` `"The request must be sent as multipart/form-data."`

#### Scenario: Fichero demasiado grande en inglés
- **DADO** (GIVEN) la API de prueba con el procesado configurado con `max-file-size` de 1 024 bytes
- **CUANDO** (WHEN) se envía con `Accept-Language: en` un fichero de 1 025 bytes que empieza por `%PDF-`
- **ENTONCES** (THEN) la respuesta es 413 con `type` `"urn:docintel:problem:file-too-large"`, `code` `"TOO_LARGE"`, `title` `"File too large"` y `detail` `"The file exceeds the maximum allowed size."`

#### Scenario: Un byte por encima del límite en el servidor real en inglés
- **DADO** (GIVEN) la aplicación arrancada en un puerto aleatorio con `docintel.processing.max-file-size=1KB`
- **CUANDO** (WHEN) se envía por HTTP a `http://127.0.0.1:<puerto>/api/documents`, con `Accept-Language: en`, un fichero de 1 025 bytes que empieza por `%PDF-` en la parte `file`
- **ENTONCES** (THEN) la respuesta es 413 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:file-too-large"`, `code` `"TOO_LARGE"`, `title` `"File too large"` y `Content-Language` `"en"`

#### Scenario: PDF ilegible en inglés
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía con `Accept-Language: en` el contenido `"%PDF-1.7\n"` seguido de 1 000 bytes `0x00`
- **ENTONCES** (THEN) la respuesta es 422 con `type` `"urn:docintel:problem:file-unreadable"`, `code` `"UNREADABLE"`, `title` `"Unreadable PDF"` y `detail` `"The PDF is damaged or cannot be read."`
- **Y** el cuerpo no contiene `"Exception"` y el clasificador falso registra 0 invocaciones

#### Scenario: Fallos del LLM en inglés
- **DADO** (GIVEN) la API de prueba con un clasificador falso que lanza, por separado, `REFUSED`, `RATE_LIMITED` y `TIMEOUT` con el mensaje `"La API de Anthropic respondió HTTP 429"`
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en` con cada uno
- **ENTONCES** (THEN) `REFUSED` da 502 con `title` `"The LLM refused the document"` y `detail` `"The model refused to process the document."`, sin `Retry-After`
- **Y** `RATE_LIMITED` da 503 con `title` `"LLM provider rate limit"`, `detail` `"The LLM provider has reached its request limit. Try again later."` y `Retry-After` `"30"`
- **Y** `TIMEOUT` da 504 con `title` `"LLM provider timeout"`, `detail` `"The LLM provider did not respond in time. Try again later."` y `Retry-After` `"30"`
- **Y** los tres tienen `stage` `"CLASSIFICATION"`, `reason` igual al nombre del motivo y `retryable` igual que en español, y ningún cuerpo contiene `"Anthropic"`

#### Scenario: Error interno en inglés
- **DADO** (GIVEN) la API de prueba con un clasificador falso que lanza `IllegalStateException("fallo interno con F-2026/001")`
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 500 con `type` `"urn:docintel:problem:internal-error"`, `title` `"Internal error"`, `detail` `"Internal error while processing the document"` y exactamente las claves `type`, `title`, `status`, `detail` e `instance`

#### Scenario: 404, 405 y 406 en inglés
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envían con `Accept-Language: en`, por separado, `GET /api/inexistente`, `DELETE /api/documents` y el PDF de la factura con `Accept: application/xml`
- **ENTONCES** (THEN) la primera es 404 con `title` `"Resource not found"` y `detail` `"The requested path does not exist."`
- **Y** la segunda es 405 con `title` `"Method not allowed"`, `detail` `"The HTTP method is not allowed on this path."` y `Allow` con exactamente los métodos `GET` y `POST`
- **Y** la tercera es 406 con `title` `"Response format not acceptable"` y `detail` `"The API can only respond with application/json."`, y el clasificador falso registra 0 invocaciones
- **Y** las tres tienen el mismo `type` e `instance` que sin `Accept-Language` y `Content-Language` `"en"`

### Requirement: Contenido que no se traduce
El idioma NO DEBE (MUST NOT) cambiar:

- los códigos, los valores de enumerados y los `type` URN;
- los nombres de campos JSON y las rutas;
- los valores extraídos o corregidos, las citas, los `rawValue` y los argumentos;
- el nombre y el motivo de cada acción de revisión;
- `classification.reason`, que es texto generado por el modelo y DEBE devolverse tal cual.

Solo cambian `title`, `detail` y los `message` de hallazgos, avisos y errores de revisión.

#### Scenario: Mismo cuerpo salvo los mensajes
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total`
  `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`, y un PDF de 2 páginas: la 1 con las líneas de la factura y
  la 2 escaneada, con el OCR falso respondiendo `UNAVAILABLE`
- **CUANDO** (WHEN) se envía ese PDF sin `Accept-Language` y otra vez con `Accept-Language: en`
- **ENTONCES** (THEN) los dos cuerpos son iguales, en comparación JSON estricta, después de quitar
  `processing.durationMillis` y la clave `message` de cada elemento de `validation.findings`, de
  `review.validation.findings` y de `processing.warnings`
- **Y** en la respuesta en inglés:
  - `classification.reason` es `"Contiene 'FACTURA Nº F-2026/001'"`;
  - `validation.findings[0].code` es `"TOTAL_INCOHERENTE"` y `validation.findings[0].path` es `"total"`;
  - `extraction.fields.total` es `{"value": "180.00", "page": 1, "quote": "TOTAL 181,50"}`

#### Scenario: Motivo de un documento no soportado
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[UNSUPPORTED]` y el motivo
  `"Contrato de arrendamiento, no es factura ni albarán"`
- **CUANDO** (WHEN) se envía un PDF generado de 1 página con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"` y
  `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 201 con `status` `"UNSUPPORTED"`, `outcome` `"UNSUPPORTED"` y
  `classification` `{"candidates": ["UNSUPPORTED"], "reason": "Contrato de arrendamiento, no es factura ni albarán"}`

#### Scenario: Extensiones de los errores sin traducir
- **DADO** (GIVEN) la API de prueba y un PDF generado cifrado con la contraseña de usuario `"secreta"`
- **CUANDO** (WHEN) se envía con `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 422 con `type` `"urn:docintel:problem:file-encrypted"`, `code` `"ENCRYPTED"`,
  `title` `"Password-protected PDF"` y `detail` `"The PDF requires a password to be opened."`

### Requirement: Consulta de un documento guardado
`GET /api/documents/{id}` DEBE (MUST) responder 200 con `Content-Type` `application/json` y el mismo cuerpo que la
subida de ese documento, salvo `review`, que muestra la revisión actual. Los mensajes de hallazgos y avisos DEBEN generarse en el idioma de la petición. NO DEBE
invocar al pipeline ni devolver el texto de las páginas.

#### Scenario: Consulta tras la subida
- **DADO** (GIVEN) la API de prueba con la factura completa, después de enviar el PDF de la factura y recibir 201 con
  el cuerpo `B`
- **CUANDO** (WHEN) se envía `GET` a la ruta de su cabecera `Location`, sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 200 con `Content-Type` `application/json` y un cuerpo igual a `B` en comparación
  JSON estricta
- **Y** el cuerpo no contiene `"Concepto"`, y el clasificador falso y el extractor falso registran 1 invocación cada
  uno

#### Scenario: Consulta en otro idioma
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total`
  `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`, y un PDF de 2 páginas (la 1 con las líneas de la factura y
  la 2 escaneada, con el OCR falso respondiendo `UNAVAILABLE`), ya enviado sin `Accept-Language`
- **CUANDO** (WHEN) se envía `GET /api/documents/{id}` de ese documento con `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 200 con `Content-Language` `"en"`, y el hallazgo `TOTAL_INCOHERENTE` tiene
  `message` `"The total (180.00) does not match base + VAT − withholding (181.50)."`
- **Y** `processing.warnings` es `[{"code": "OCR_UNAVAILABLE", "page": 2, "message": "OCR is not available on page 2."}]`

## REMOVED Requirements

### Requirement: Métodos de la ruta de un documento

**Reason**: exigía que `GET /api/documents` diera 405, y ahora esa ruta devuelve la lista de documentos.

**Migration**: lo sustituye «Métodos de las rutas de documentos», que conserva sus otros dos escenarios sin cambios.
