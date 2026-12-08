# document-api Specification

## Purpose

Define la API REST síncrona que recibe un PDF y devuelve el resultado del flujo completo: el endpoint multipart, el
contrato JSON de la respuesta, los errores como Problem Details (RFC 9457) y las protecciones de la demo local. En sus
escenarios, «la API de prueba» es el controlador y su `@RestControllerAdvice` probados con MockMvc y un
`DocumentPipeline` real montado como «el pipeline de prueba» de `document-pipeline` (procesado real, OCR falso,
clasificador y extractor falsos); «el PDF de la factura», «los metadatos de clasificación» y «los metadatos de
extracción» son los de `document-pipeline`; y «la factura completa» es el pipeline de prueba con un clasificador falso
que devuelve `[INVOICE]`, motivo `"Contiene 'FACTURA Nº F-2026/001'"` y los metadatos de clasificación, y un extractor
falso con la fixture `invoice-f-2026-001` y los metadatos de extracción.

## Requirements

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

### Requirement: Contrato JSON de la respuesta
La respuesta DEBE (MUST) usar DTOs `record` con mapeo explícito, nombres en camelCase, importes y demás decimales como
cadena con `toPlainString()`, costes como cadena sin ceros finales, fechas ISO 8601 y cada campo como `{value, page,
quote}`, con los tres a `null` si falta. NO DEBE incluir el texto de las páginas.

#### Scenario: Valores tipados de la factura
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía el PDF de la factura
- **ENTONCES** (THEN) `extraction.fields.issueDate.value` es la cadena `"2026-11-27"`, `extraction.fields.taxableBase.value` la cadena `"150.00"`, `extraction.fields.lines[0].quantity.value` la cadena `"100"` y `extraction.fields.taxBreakdown[0].rate.value` la cadena `"21"`
- **Y** `extraction.fields.series` es exactamente `{"value": null, "page": null, "quote": null}`
- **Y** `llm.calls[0].estimatedCostUsd` es `"0.000125"` y `llm.calls[1].estimatedCostUsd` es `"0.0118"`

#### Scenario: Importe con muchas cifras sin perder precisión
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total` `{ value: "1.234.567.890,12", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se envía el PDF de la factura
- **ENTONCES** (THEN) `extraction.fields.total.value` es la cadena `"1234567890.12"`

#### Scenario: Valores tipados del albarán
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[DELIVERY_NOTE]` y un extractor falso con la fixture `delivery-note-alb-0457` sin cambios
- **CUANDO** (WHEN) se envía un PDF generado de 1 página con las líneas de `fixtures/raw/delivery-note-alb-0457.page1.txt`
- **ENTONCES** (THEN) `extraction.type` es `"DELIVERY_NOTE"` y `extraction.fields.number.value` es `"ALB-0457"`
- **Y** `extraction.fields.packageCount` es `{"value": 3, "page": 1, "quote": "Bultos: 3"}`, con `value` como número
- **Y** `extraction.fields.receiptSignaturePresent` es `{"value": true, "page": 1, "quote": "Recibí conforme"}`, con `value` como booleano
- **Y** `extraction.fields.date.value` es la cadena `"2026-11-03"` y `extraction.fields.totalWeight.value` la cadena `"12.5"`

#### Scenario: Hallazgos, incidencias y avisos en la respuesta
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total` `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }` e `issueDate` `{ value: "31/02/2026", page: 1, quote: "Fecha: 27/11/2026" }`, y un PDF de 2 páginas: la 1 con las líneas de la factura y la 2 escaneada con el OCR falso respondiendo `UNAVAILABLE`
- **CUANDO** (WHEN) se envía ese PDF
- **ENTONCES** (THEN) `status` es `"NEEDS_REVIEW"` y `validation.decision` es `"NEEDS_REVIEW"`
- **Y** `validation.findings` contiene un elemento con `code` `"TOTAL_INCOHERENTE"`, `severity` `"ERROR"` y `path` `"total"`
- **Y** `extraction.formatIssues` contiene `{"path": "issueDate", "rawValue": "31/02/2026", "page": 1, "quote": "Fecha: 27/11/2026"}`
- **Y** `processing.warnings` es `[{"code": "OCR_UNAVAILABLE", "page": 2, "message": <mensaje del aviso>}]` y `processing.ocrPages` es `[2]`

#### Scenario: Sin texto de las páginas
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía el PDF de la factura
- **ENTONCES** (THEN) el cuerpo no contiene `"Concepto"`, que está en el texto de la página 1 pero en ninguna cita

### Requirement: Estados de negocio sin error HTTP
Un documento `UNSUPPORTED`, ambiguo o sin texto NO DEBE (MUST NOT) responder con un error HTTP. DEBE guardarse y
responder como cualquier documento completado: 201 si es nuevo y 200 si es un duplicado. El cuerpo lleva `status` y
`outcome`, `extraction` y `validation` a `null`, y `documentType` `"UNSUPPORTED"` en el primer caso y `null` en los
otros dos.

#### Scenario: Contrato no soportado
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[UNSUPPORTED]` y el motivo
  `"Contrato de arrendamiento, no es factura ni albarán"`
- **CUANDO** (WHEN) se envía un PDF generado de 1 página con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"`
- **ENTONCES** (THEN) la respuesta es 201 con:
  - `status` `"UNSUPPORTED"`, `outcome` `"UNSUPPORTED"` y `documentType` `"UNSUPPORTED"`;
  - `classification` `{"candidates": ["UNSUPPORTED"], "reason": "Contrato de arrendamiento, no es factura ni albarán"}`;
  - `extraction` `null` y `validation` `null`

#### Scenario: Documento ambiguo
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[INVOICE, DELIVERY_NOTE]`
- **CUANDO** (WHEN) se envía un PDF generado de 1 página con `"ALBARÁN-FACTURA Nº 77"`
- **ENTONCES** (THEN) la respuesta es 201 con `status` `"NEEDS_REVIEW"`, `outcome` `"AMBIGUOUS"`, `documentType`
  `null` y `classification.candidates` `["INVOICE", "DELIVERY_NOTE"]`

#### Scenario: Documento sin texto
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía un PDF generado de 2 páginas en blanco
- **ENTONCES** (THEN) la respuesta es 201 con `status` `"NEEDS_REVIEW"`, `outcome` `"NO_TEXT"`, `documentType`
  `null` y `classification` `null`
- **Y** `llm` es exactamente
  `{"calls": [], "totalInputTokens": 0, "totalOutputTokens": 0, "totalLatencyMillis": 0, "totalEstimatedCostUsd": "0"}`
- **Y** el último elemento de `processing.warnings` tiene `code` `"NO_TEXT_IN_DOCUMENT"` y `page` `null`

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

### Requirement: Fichero demasiado grande
El límite de multipart DEBE (MUST) derivarse de `docintel.processing.max-file-size`: el tamaño máximo del fichero es
ese valor y el de la petición es ese valor más 1 048 576 bytes. El umbral de escritura a disco (`fileSizeThreshold`)
DEBE ser igual al tamaño máximo del fichero, para que la parte subida no se escriba en un temporal. Superar el límite,
o un rechazo `TOO_LARGE`, DEBE responder 413 `file-too-large` con `code` `TOO_LARGE`.

#### Scenario: Límites por defecto alineados
- **DADO** (GIVEN) el contexto de Spring con la configuración por defecto
- **CUANDO** (WHEN) se consulta el bean `MultipartConfigElement`
- **ENTONCES** (THEN) `maxFileSize` es 10 485 760, `maxRequestSize` es 11 534 336 y `fileSizeThreshold` es 10 485 760 (igual que `maxFileSize`)

#### Scenario: Un byte por encima del límite en el servidor real
- **DADO** (GIVEN) la aplicación arrancada en un puerto aleatorio con `docintel.processing.max-file-size=1KB`
- **CUANDO** (WHEN) se envía por HTTP a `http://127.0.0.1:<puerto>/api/documents` un fichero de 1 025 bytes que empieza por `%PDF-` en la parte `file`
- **ENTONCES** (THEN) la respuesta es 413 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:file-too-large"`, `code` `"TOO_LARGE"` y `detail` `"El fichero supera el tamaño máximo permitido."`

#### Scenario: Exactamente el límite en el servidor real
- **DADO** (GIVEN) la aplicación arrancada en un puerto aleatorio con `docintel.processing.max-file-size=1KB`
- **CUANDO** (WHEN) se envía por HTTP a `http://127.0.0.1:<puerto>/api/documents` un fichero de exactamente 1 024 bytes formado por `%PDF-1.7\n` y relleno de bytes `0x00`
- **ENTONCES** (THEN) la respuesta es 422 con `type` `"urn:docintel:problem:file-unreadable"`, no 413

#### Scenario: Rechazo TOO_LARGE del procesado
- **DADO** (GIVEN) la API de prueba con el procesado configurado con `max-file-size` de 1 024 bytes
- **CUANDO** (WHEN) se envía con MockMvc un fichero de 1 025 bytes que empieza por `%PDF-`
- **ENTONCES** (THEN) la respuesta es 413 con `type` `"urn:docintel:problem:file-too-large"` y `code` `"TOO_LARGE"`

### Requirement: Fichero no procesable
Los rechazos `NOT_A_PDF`, `ENCRYPTED`, `UNREADABLE`, `NO_PAGES` y `TOO_MANY_PAGES` DEBEN (MUST) responder 422 con
`type` `urn:docintel:problem:file-<código en kebab>`, la extensión `code` y el `title` y `detail` fijos de su código
(tabla de la decisión 9). NO DEBEN devolver el mensaje del procesado ni llamar al LLM.

#### Scenario: Rechazos del PDF
- **DADO** (GIVEN) la API de prueba y, por separado: los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00`; un PDF generado cifrado con contraseña de usuario `"secreta"`; el contenido `"%PDF-1.7\n"` seguido de 1 000 bytes `0x00`; un PDF generado sin páginas; y un PDF generado de 51 páginas en blanco
- **CUANDO** (WHEN) se envía cada uno en la parte `file`
- **ENTONCES** (THEN) cada respuesta es 422 con, respectivamente, `type` `"urn:docintel:problem:file-not-a-pdf"`, `"…:file-encrypted"`, `"…:file-unreadable"`, `"…:file-no-pages"` y `"…:file-too-many-pages"`, y `code` `"NOT_A_PDF"`, `"ENCRYPTED"`, `"UNREADABLE"`, `"NO_PAGES"` y `"TOO_MANY_PAGES"`
- **Y** cada `title` y cada `detail` son exactamente los de su código en la tabla de textos de la decisión 9 del diseño
- **Y** el `detail` de `UNREADABLE` es exactamente `"El PDF está dañado o no se puede leer."` y ningún cuerpo contiene `"Exception"`
- **Y** el clasificador falso registra 0 invocaciones

#### Scenario: Fichero vacío
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía una parte `file` de 0 bytes con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) la respuesta es 422 con `type` `"urn:docintel:problem:file-not-a-pdf"`, `code` `"NOT_A_PDF"` y `detail` `"El fichero no empieza por la firma %PDF- de un documento PDF."`

### Requirement: Fallos del proveedor de LLM
Un `Failed` DEBE (MUST) responder 503 con `NOT_CONFIGURED`, `RATE_LIMITED` o `PROVIDER_UNAVAILABLE`; 504 con
`TIMEOUT`; y 502 con el resto. `type` es `urn:docintel:problem:llm-<motivo en kebab>`, con las extensiones `stage`,
`reason` y `retryable`, `detail` fijo por motivo sin el mensaje del proveedor y `Retry-After: 30` solo si es
reintentable.

#### Scenario: Tabla de motivos
- **DADO** (GIVEN) la API de prueba con un clasificador falso que lanza `ExtractionFailedException` con cada motivo del catálogo y el mensaje `"La API de Anthropic respondió HTTP 404 (not_found_error): model: claude-inexistente-1"`
- **CUANDO** (WHEN) se envía el PDF de la factura con cada uno
- **ENTONCES** (THEN) los estados son: `NOT_CONFIGURED` 503, `AUTHENTICATION_FAILED` 502, `REQUEST_REJECTED` 502, `RATE_LIMITED` 503, `PROVIDER_UNAVAILABLE` 503, `TIMEOUT` 504, `TRUNCATED` 502, `REFUSED` 502, `EMPTY_RESPONSE` 502 e `INVALID_RESPONSE` 502
- **Y** los `type` son `"urn:docintel:problem:llm-not-configured"`, `"…:llm-authentication-failed"`, `"…:llm-request-rejected"`, `"…:llm-rate-limited"`, `"…:llm-provider-unavailable"`, `"…:llm-timeout"`, `"…:llm-truncated"`, `"…:llm-refused"`, `"…:llm-empty-response"` y `"…:llm-invalid-response"`
- **Y** todos tienen `stage` `"CLASSIFICATION"`, `reason` igual al nombre del motivo y `retryable` igual a `retryable()` del motivo
- **Y** cada `title` y cada `detail` son exactamente los de su `type` en la tabla de textos de la decisión 9 del diseño; por ejemplo, el `detail` de `RATE_LIMITED` es exactamente `"El proveedor de LLM ha alcanzado su límite de peticiones. Inténtalo más tarde."` y el de `NOT_CONFIGURED` es exactamente `"El servicio no está configurado: falta la clave del proveedor de LLM."`
- **Y** ningún cuerpo contiene `"claude-inexistente-1"` ni `"not_found_error"`

#### Scenario: Retry-After solo si es reintentable
- **DADO** (GIVEN) la API de prueba con un clasificador falso que lanza, por separado, `RATE_LIMITED`, `PROVIDER_UNAVAILABLE`, `TIMEOUT`, `NOT_CONFIGURED` y `REFUSED`
- **CUANDO** (WHEN) se envía el PDF de la factura con cada uno
- **ENTONCES** (THEN) las tres primeras respuestas llevan la cabecera `Retry-After` `"30"` y las dos últimas no llevan cabecera `Retry-After`

#### Scenario: Fallo en la etapa de extracción
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[INVOICE]` y un extractor falso que lanza `TIMEOUT`
- **CUANDO** (WHEN) se envía el PDF de la factura
- **ENTONCES** (THEN) la respuesta es 504 con `type` `"urn:docintel:problem:llm-timeout"`, `stage` `"EXTRACTION"`, `reason` `"TIMEOUT"`, `retryable` `true` y `Retry-After` `"30"`

### Requirement: Error interno genérico
Cualquier excepción no prevista DEBE (MUST) responder 500 con `type` `urn:docintel:problem:internal-error`, `detail`
igual a `problem.internal-error.detail` en el idioma de la respuesta (en español, `"Error interno al procesar el
documento"`) y solo los campos `type`, `title`, `status`, `detail` e `instance`. El log DEBE registrar solo el nombre
de la clase de la excepción, sin mensaje ni traza.

#### Scenario: Excepción inesperada en el pipeline
- **DADO** (GIVEN) la API de prueba con un clasificador falso que lanza `IllegalStateException("fallo interno con F-2026/001")` y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se envía el PDF de la factura
- **ENTONCES** (THEN) la respuesta es 500 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:internal-error"`, `detail` `"Error interno al procesar el documento"` y exactamente las claves `type`, `title`, `status`, `detail` e `instance`
- **Y** el cuerpo no contiene `"IllegalStateException"`, `"F-2026/001"` ni `"at com.docintel"`
- **Y** la salida capturada contiene `"IllegalStateException"` y no contiene `"F-2026/001"` ni `"\tat "`

### Requirement: Demo local protegida
`application.properties` DEBE (MUST) fijar `server.address=127.0.0.1`. Sin clave, `POST /api/documents` DEBE responder
503 `llm-not-configured` sin ninguna llamada de red.

#### Scenario: Solo en local
- **DADO** (GIVEN) la aplicación arrancada con su `application.properties` y sin la variable `SERVER_ADDRESS`
- **CUANDO** (WHEN) se consulta la propiedad `server.address`
- **ENTONCES** (THEN) es `"127.0.0.1"`

#### Scenario: Sin clave no se llama al proveedor
- **DADO** (GIVEN) la aplicación arrancada con `@SpringBootTest`, con la propiedad `docintel.extraction.claude.api-key=` (vacía) y con `docintel.extraction.claude.base-url` apuntando al servidor HTTP falso
- **CUANDO** (WHEN) se envía el PDF de la factura a `POST /api/documents`
- **ENTONCES** (THEN) la respuesta es 503 con `type` `"urn:docintel:problem:llm-not-configured"`, `stage` `"CLASSIFICATION"` y `retryable` `false`
- **Y** el servidor falso no ha recibido ninguna petición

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

### Requirement: Idioma de la respuesta
La API DEBE (MUST) responder en `es` o `en` según `Accept-Language`, con un `LocaleResolver` propio que respeta los
pesos, ignora la región y las mayúsculas, ignora `*` y los rangos con `q=0`, y elige `es` si la cabecera falta, está
en blanco, está mal formada o no pide ningún idioma admitido. NO DEBE usar el idioma del sistema ni el que interpreta
el contenedor.

#### Scenario: Variantes de los idiomas admitidos
- **DADO** (GIVEN) el `LocaleResolver` de la API
- **CUANDO** (WHEN) se resuelve una petición con `Accept-Language`, por separado, `en`, `EN`, `en-US`, `en-GB, es;q=0.9`, `es`, `es-ES` y `es-419`
- **ENTONCES** (THEN) el idioma es, respectivamente, `en`, `en`, `en`, `en`, `es`, `es` y `es`, siempre sin región

#### Scenario: Lista con pesos
- **DADO** (GIVEN) el `LocaleResolver` de la API
- **CUANDO** (WHEN) se resuelve una petición con `Accept-Language` `fr;q=0.9, en;q=0.8`, y otra con `en;q=0.5, es;q=0.9`
- **ENTONCES** (THEN) el idioma es `en` en la primera y `es` en la segunda

#### Scenario: Idioma no admitido o cabecera ausente
- **DADO** (GIVEN) el `LocaleResolver` de la API y el idioma por defecto de la JVM cambiado a `Locale.ENGLISH` durante el test
- **CUANDO** (WHEN) se resuelve una petición sin `Accept-Language` y otras con `""`, `fr`, `de-DE`, `*` y `en;q=0`
- **ENTONCES** (THEN) el idioma es `es` en todas

#### Scenario: Cabecera mal formada
- **DADO** (GIVEN) el `LocaleResolver` de la API y el idioma por defecto de la JVM cambiado a `Locale.ENGLISH` durante el test
- **CUANDO** (WHEN) se resuelve una petición con `Accept-Language`, por separado, `en;q=abc`, `@@@` y `en-`
- **ENTONCES** (THEN) el idioma es `es` en todas y no se lanza ninguna excepción

#### Scenario: Sin cabecera, los textos siguen en español
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `POST /api/documents` con `Content-Type` `application/json` y sin `Accept-Language`, y otra vez con `Accept-Language: fr`
- **ENTONCES** (THEN) las dos respuestas son 415 con `title` `"Tipo de contenido no admitido"`

#### Scenario: Cabecera mal formada en la API
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `POST /api/documents` con `Content-Type` `application/json` y `Accept-Language: en;q=abc`
- **ENTONCES** (THEN) la respuesta es 415, no 500, con `title` `"Tipo de contenido no admitido"`

#### Scenario: Idioma en el servidor real
- **DADO** (GIVEN) la aplicación arrancada en un puerto aleatorio
- **CUANDO** (WHEN) se envía por HTTP `POST http://127.0.0.1:<puerto>/api/documents` con `Content-Type` `multipart/form-data; boundary=XYZ` y el cuerpo `"esto no es multipart"`, una vez con `Accept-Language: en-US` y otra con `Accept-Language: en;q=abc`
- **ENTONCES** (THEN) la primera respuesta es 400 con `title` `"Invalid request"` y `Content-Language` `"en"`
- **Y** la segunda es 400 con `title` `"Petición no válida"` y `Content-Language` `"es"`

### Requirement: Cabeceras de idioma
Toda respuesta de la API, de éxito o de error, DEBE (MUST) llevar `Content-Language` con el idioma resuelto (`es` o
`en`, sin región) y una cabecera `Vary` que incluya `Accept-Language`.

#### Scenario: Respuesta 201 en inglés
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en-US,en;q=0.9`
- **ENTONCES** (THEN) la respuesta es 201 con `Content-Language` `"en"`
- **Y** alguno de los valores de `Vary` es `"Accept-Language"`

#### Scenario: Respuesta 200 en inglés
- **DADO** (GIVEN) la API de prueba con la factura completa, después de enviar el PDF de la factura sin
  `Accept-Language` y recibir 201
- **CUANDO** (WHEN) se envía otra vez el mismo PDF con `Accept-Language: en-US,en;q=0.9`
- **ENTONCES** (THEN) la respuesta es 200 (duplicado) con `Content-Language` `"en"`
- **Y** alguno de los valores de `Vary` es `"Accept-Language"`

#### Scenario: Consulta en inglés
- **DADO** (GIVEN) la API de prueba con la factura completa, después de enviar el PDF de la factura sin
  `Accept-Language` y recibir 201
- **CUANDO** (WHEN) se envía `GET` a la ruta de su cabecera `Location` con `Accept-Language: en-US,en;q=0.9`
- **ENTONCES** (THEN) la respuesta es 200 con `Content-Language` `"en"`
- **Y** alguno de los valores de `Vary` es `"Accept-Language"`

#### Scenario: Error sin cabecera
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `POST /api/documents` con `Content-Type` `application/json` y sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 415 con `Content-Language` `"es"` y alguno de los valores de `Vary` es
  `"Accept-Language"`

#### Scenario: Idioma no admitido
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `GET /api/inexistente` con `Accept-Language: fr-FR`
- **ENTONCES** (THEN) la respuesta es 404 con `Content-Language` `"es"` y `title` `"Recurso no encontrado"`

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

### Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta
El `message` de cada hallazgo y de cada aviso de cada respuesta con un documento (201 o 200, de `POST` o de `GET`)
DEBE (MUST) generarse en el idioma de la respuesta con la plantilla `finding.<CODE>` o `warning.<CODE>` y los `args`
del hallazgo o del aviso, insertados literalmente, sin formato numérico ni de fecha por idioma. NO DEBE contener
`ProcessingWarning.message` ni el detalle del OCR.

#### Scenario: Hallazgo con argumentos en los dos idiomas
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total` `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se envía el PDF de la factura sin `Accept-Language` y otra vez con `Accept-Language: en`
- **ENTONCES** (THEN) sin cabecera, el hallazgo `TOTAL_INCOHERENTE` tiene `message` `"El total (180.00) no coincide con base + IVA − IRPF (181.50)."`
- **Y** con `en`, el mismo hallazgo tiene `message` `"The total (180.00) does not match base + VAT − withholding (181.50)."`

#### Scenario: Aviso con página sin el detalle del OCR
- **DADO** (GIVEN) la API de prueba con la factura completa, un PDF de 2 páginas (la 1 con las líneas de la factura y la 2 escaneada) y el OCR falso respondiendo `UNAVAILABLE` con el detalle `"tesseract no encontrado"`
- **CUANDO** (WHEN) se envía ese PDF sin `Accept-Language` y otra vez con `Accept-Language: en`
- **ENTONCES** (THEN) sin cabecera, `processing.warnings` es `[{"code": "OCR_UNAVAILABLE", "page": 2, "message": "OCR no disponible en la página 2."}]`
- **Y** con `en`, es `[{"code": "OCR_UNAVAILABLE", "page": 2, "message": "OCR is not available on page 2."}]`
- **Y** ninguna de las dos respuestas contiene `"tesseract no encontrado"`

#### Scenario: Detalle del OCR solo en el log
- **DADO** (GIVEN) la API de prueba con la factura completa, un PDF de 2 páginas (la 1 con las líneas de la factura y la 2 escaneada), el OCR falso respondiendo `UNAVAILABLE` con el detalle `"tesseract no encontrado"` y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se envía ese PDF con `Accept-Language: en` y el nombre `"factura-cliente-secreto.pdf"`
- **ENTONCES** (THEN) el cuerpo de la respuesta no contiene `"tesseract no encontrado"`
- **Y** la salida capturada contiene `"tesseract no encontrado"` y `"OCR_UNAVAILABLE"`, y no contiene `"factura-cliente-secreto"`

#### Scenario: Argumento con comillas simples y llaves
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total` `{ value: "12'5 {0}", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en`
- **ENTONCES** (THEN) hay un hallazgo `FORMATO_INVALIDO` en `total` con `message` exactamente `"Value with an invalid format: \"12'5 {0}\"."`

#### Scenario: Números sin separadores ni redondeo
- **DADO** (GIVEN) el componente de mensajes de la API con el `MessageSource` de un `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las propiedades de `application.properties`, el aviso `OCR_PAGE_TOO_LARGE` de la página 1234 con `args` `["1234", "40000000", "150"]` y el hallazgo `CUOTA_IVA_INCOHERENTE` con `args` `["0.0001", "1234567.123456"]`
- **CUANDO** (WHEN) se generan sus mensajes con `es` y con `en`
- **ENTONCES** (THEN) en `es` el aviso es `"La página 1234 es demasiado grande para renderizarla con 40000000 píxeles como máximo a 150 DPI o más."` y en `en` `"Page 1234 is too large to render with at most 40000000 pixels at 150 DPI or more."`
- **Y** los dos mensajes del hallazgo contienen `"0.0001"` y `"1234567.123456"`, y ninguno contiene `"1.234.567"` ni `"1,234,567"`

#### Scenario: Hallazgo sin argumentos
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `number` `{ value: null, page: null, quote: null }`
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en`
- **ENTONCES** (THEN) hay un hallazgo `CAMPO_OBLIGATORIO_AUSENTE` en `number` con `message` `"The required field is missing."`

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

### Requirement: Registro en un único idioma
Los logs de la API y del pipeline DEBEN (MUST) escribirse siempre en español, sean cuales sean `Accept-Language` y
el idioma de la respuesta. NO DEBEN usar `MessageSource` ni el idioma de la petición.

#### Scenario: Error interno pedido en inglés
- **DADO** (GIVEN) la API de prueba con un clasificador falso que lanza `IllegalStateException("fallo interno con F-2026/001")` y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en`
- **ENTONCES** (THEN) el `detail` de la respuesta es `"Internal error while processing the document"`
- **Y** la salida capturada contiene `"Error interno al procesar la petición: java.lang.IllegalStateException"` y no contiene `"Internal error"`

#### Scenario: Documento procesado pedido en inglés
- **DADO** (GIVEN) la API de prueba con la factura completa y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en`
- **ENTONCES** (THEN) la salida capturada contiene `"Documento procesado: resultado=EXTRACTED, estado=VALID"`

### Requirement: Traducción solo en la API
Solo `com.docintel.document.api..` DEBE (MUST) depender de `MessageSource`, `LocaleResolver`,
`org.springframework.context.i18n..`, `java.text.MessageFormat` o `java.util.ResourceBundle`. `validation`,
`processing`, `extraction` y el núcleo de `document` NO DEBEN conocer idiomas ni plantillas de mensajes.

#### Scenario: Regla de arquitectura de la traducción
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) ninguna clase fuera de `com.docintel.document.api..` depende de `org.springframework.context.MessageSource`, `org.springframework.web.servlet.LocaleResolver`, `org.springframework.context.i18n..`, `java.text.MessageFormat` ni `java.util.ResourceBundle`

### Requirement: Subida de un documento ya guardado
Si `DocumentService` devuelve `Duplicate`, `POST /api/documents` DEBE (MUST) responder 200 sin `Location`, con el
cuerpo del documento guardado (mismo `id`) y sus mensajes en el idioma de la petición, sin invocar al pipeline. En
los escenarios de `document-api`, la API de prueba usa un `DocumentService` con su pipeline de prueba, un reloj fijo
y un repositorio en memoria vacío al empezar cada test.

#### Scenario: La misma factura con otro nombre
- **DADO** (GIVEN) la API de prueba con la factura completa, después de enviar el PDF de la factura con el nombre
  `"factura.pdf"` y recibir 201 con un `id`
- **CUANDO** (WHEN) se envían los mismos bytes con el nombre `"copia.pdf"`
- **ENTONCES** (THEN) la respuesta es 200, sin cabecera `Location`, con el mismo `id` y con `processing.fileName`
  `"factura.pdf"`
- **Y** el clasificador falso y el extractor falso registran 1 invocación cada uno

#### Scenario: Duplicado pedido en otro idioma
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total`
  `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`, después de enviar el PDF de la factura sin
  `Accept-Language`
- **CUANDO** (WHEN) se envía otra vez el mismo PDF con `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 200 con `Content-Language` `"en"`
- **Y** el hallazgo `TOTAL_INCOHERENTE` tiene `message`
  `"The total (180.00) does not match base + VAT − withholding (181.50)."`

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

### Requirement: Documento no encontrado
`GET /api/documents/{id}` DEBE (MUST) responder 404 si el id no es un UUID o si no hay ningún documento con ese id.
La respuesta DEBE tener `type` `urn:docintel:problem:document-not-found`, `instance` igual a la ruta y solo las claves
`type`, `title`, `status`, `detail` e `instance`, con los textos del idioma de la respuesta.

#### Scenario: Id inexistente
- **DADO** (GIVEN) la API de prueba sin ningún documento
- **CUANDO** (WHEN) se envía `GET /api/documents/3f2b8c1e-0000-4000-8000-000000000000` sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 404 con:
  - `Content-Type` `application/problem+json`;
  - `type` `"urn:docintel:problem:document-not-found"`;
  - `instance` `"/api/documents/3f2b8c1e-0000-4000-8000-000000000000"`;
  - `title` `"Documento no encontrado"` y `detail` `"No existe ningún documento con ese identificador."`
- **Y** el cuerpo tiene exactamente las claves `type`, `title`, `status`, `detail` e `instance`

#### Scenario: Id que no es un UUID
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envían, por separado, `GET /api/documents/abc` y `GET /api/documents/123`
- **ENTONCES** (THEN) las dos respuestas son 404 con `type` `"urn:docintel:problem:document-not-found"` e `instance`
  igual a la ruta pedida
- **Y** ningún cuerpo contiene `"Exception"` ni `"UUID"`

#### Scenario: Id inexistente en inglés
- **DADO** (GIVEN) la API de prueba sin ningún documento
- **CUANDO** (WHEN) se envía `GET /api/documents/3f2b8c1e-0000-4000-8000-000000000000` con `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 404 con `title` `"Document not found"`, `detail`
  `"There is no document with that identifier."` y `Content-Language` `"en"`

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
