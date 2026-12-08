## MODIFIED Requirements

### Requirement: Endpoint de procesamiento de documentos
`POST /api/documents` DEBE (MUST) aceptar `multipart/form-data` con el fichero en la parte `file` y pasar sus bytes y su
nombre original a `DocumentService`. Salvo que se pida el flujo de eventos, si el documento es nuevo y el resultado es
`Completed`, DEBE responder 201 con `Content-Type` `application/json`, la cabecera `Location: /api/documents/{id}` y el
resultado completo. El primer campo del cuerpo es `id`, el UUID del documento guardado.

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
- **ENTONCES** (THEN) la respuesta es 406 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:not-acceptable"`, `instance` `"/api/documents"`, `title` `"Formato de respuesta no admitido"` y `detail` `"La API no puede responder en ninguno de los formatos pedidos en la cabecera Accept."`
- **Y** el clasificador falso y el extractor falso registran 0 invocaciones

#### Scenario: Ningún error sale con el formato por defecto de Spring
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envían, por separado, `GET /api/inexistente`, `DELETE /api/documents` y el PDF de la factura con `Accept: application/xml`
- **ENTONCES** (THEN) ningún cuerpo tiene `type` `"about:blank"` ni contiene `"Not Found"`, `"Method Not Allowed"`, `"Not Acceptable"`, `"NoResourceFoundException"` ni `"HttpRequestMethodNotSupportedException"`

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
- **Y** la tercera es 406 con `title` `"Response format not acceptable"` y `detail` `"The API cannot respond in any of the formats requested in the Accept header."`, y el clasificador falso registra 0 invocaciones
- **Y** las tres tienen el mismo `type` e `instance` que sin `Accept-Language` y `Content-Language` `"en"`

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
- **Y** cada `title`, cada `detail` y cada texto de `review-error` son exactamente los de la tabla de textos de su idioma,
  salvo el `detail` de `not-acceptable`, que es el de la decisión 1 del diseño de `add-processing-progress`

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

## ADDED Requirements

### Requirement: Elección entre JSON y flujo de eventos
`POST /api/documents` DEBE (MUST) responder con el flujo de `processing-progress` si `Accept` admite `text/event-stream` y no
`application/json`, o si lo prefiere por peso o, con el mismo peso, por orden. Sin `Accept` o con solo `*/*` DEBE responder con
JSON. Los demás requisitos de `document-api` sobre los códigos, las cabeceras y el cuerpo de esta subida describen la
respuesta JSON.

#### Scenario: Peticiones que reciben JSON
- **DADO** (GIVEN) la API de prueba con la factura completa, vacía antes de cada petición
- **CUANDO** (WHEN) se envía el PDF de la factura, por separado, sin `Accept` y con `Accept` `*/*`, `application/json`,
  `application/json, text/plain, */*`, `application/json, text/event-stream` y `text/event-stream;q=0.5, application/json`
- **ENTONCES** (THEN) todas las respuestas son 201 con `Content-Type` `application/json` y cabecera `Location`

#### Scenario: Peticiones que reciben el flujo
- **DADO** (GIVEN) la API de prueba con la factura completa, vacía antes de cada petición
- **CUANDO** (WHEN) se envía el PDF de la factura, por separado, con `Accept` `text/event-stream`, `text/event-stream, */*`,
  `text/event-stream, application/json` y `text/event-stream, application/json;q=0.5`
- **ENTONCES** (THEN) todas las respuestas son 200 con `Content-Type` `text/event-stream` y sin cabecera `Location`
