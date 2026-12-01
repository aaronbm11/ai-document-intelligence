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
`POST /api/documents` DEBE (MUST) aceptar `multipart/form-data` con el fichero en la parte `file`, pasar sus bytes y
su nombre original al pipeline y, si el resultado es `Completed`, responder 200 con `Content-Type` `application/json`
y el resultado completo.

#### Scenario: Factura válida
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía `POST /api/documents` con el PDF de la factura en la parte `file` y el nombre `"factura.pdf"`
- **ENTONCES** (THEN) la respuesta es 200 con `Content-Type` `application/json`
- **Y** el cuerpo es igual, en comparación JSON estricta, a `document-api/invoice-f-2026-001.response.json` salvo `processing.sizeBytes`, que es el tamaño del PDF enviado, y `processing.durationMillis`, que es un entero ≥ 0
- **Y** el cuerpo tiene `status` `"VALID"`, `outcome` `"EXTRACTED"`, `documentType` `"INVOICE"`, `extraction.fields.total` `{"value": "181.50", "page": 1, "quote": "TOTAL 181,50"}` y `llm.totalEstimatedCostUsd` `"0.011925"`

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

### Requirement: Estados de negocio con 200
Un documento `UNSUPPORTED`, ambiguo o sin texto NO DEBE (MUST NOT) responder con un error HTTP: DEBE responder 200 con
`status` y `outcome`, `extraction` y `validation` a `null`, y `documentType` `"UNSUPPORTED"` en el primer caso y
`null` en los otros dos.

#### Scenario: Contrato no soportado
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[UNSUPPORTED]` y motivo `"Contrato de arrendamiento, no es factura ni albarán"`
- **CUANDO** (WHEN) se envía un PDF generado de 1 página con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"`
- **ENTONCES** (THEN) la respuesta es 200 con `status` `"UNSUPPORTED"`, `outcome` `"UNSUPPORTED"`, `documentType` `"UNSUPPORTED"`, `classification` `{"candidates": ["UNSUPPORTED"], "reason": "Contrato de arrendamiento, no es factura ni albarán"}`, `extraction` `null` y `validation` `null`

#### Scenario: Documento ambiguo
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[INVOICE, DELIVERY_NOTE]`
- **CUANDO** (WHEN) se envía un PDF generado de 1 página con `"ALBARÁN-FACTURA Nº 77"`
- **ENTONCES** (THEN) la respuesta es 200 con `status` `"NEEDS_REVIEW"`, `outcome` `"AMBIGUOUS"`, `documentType` `null` y `classification.candidates` `["INVOICE", "DELIVERY_NOTE"]`

#### Scenario: Documento sin texto
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía un PDF generado de 2 páginas en blanco
- **ENTONCES** (THEN) la respuesta es 200 con `status` `"NEEDS_REVIEW"`, `outcome` `"NO_TEXT"`, `documentType` `null` y `classification` `null`
- **Y** `llm` es exactamente `{"calls": [], "totalInputTokens": 0, "totalOutputTokens": 0, "totalLatencyMillis": 0, "totalEstimatedCostUsd": "0"}`
- **Y** el último elemento de `processing.warnings` tiene `code` `"NO_TEXT_IN_DOCUMENT"` y `page` `null`

### Requirement: Errores como Problem Details
Las respuestas de error de los casos de la tabla de la decisión 9 del diseño (400, 413, 415, 422, 502/503/504 y
500) DEBEN (MUST) tener `Content-Type` `application/problem+json` y un cuerpo RFC 9457 con `type`
(`urn:docintel:problem:<slug>`), `title` y `detail` fijos de esa tabla, `status` e `instance` igual a la ruta. NO
DEBEN contener la clave, texto del documento, nombres de excepciones ni trazas. Una `MultipartException` DEBE dar 400.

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
`"Error interno al procesar el documento"` y solo los campos `type`, `title`, `status`, `detail` e `instance`. El log
DEBE registrar solo el nombre de la clase de la excepción, sin mensaje ni traza.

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
Con el contexto completo de Spring, el adaptador apuntando al servidor HTTP falso y respuestas grabadas, un `POST`
DEBE (MUST) producir una petición de clasificación seguida de una de extracción y el JSON final con la validación. La
respuesta y los logs NO DEBEN contener la clave ni texto del documento que no esté en una cita.

#### Scenario: Factura de principio a fin
- **DADO** (GIVEN) la aplicación arrancada con `@SpringBootTest`, clave `sk-ant-test-0000`, `max-retries` `0`, `base-url` del servidor falso, la captura de la salida estándar y de errores, y el servidor falso preparado con la respuesta correcta de clasificación de `claude-classification` seguida de la respuesta correcta de factura de `claude-extraction`
- **CUANDO** (WHEN) se envía el PDF de la factura a `POST /api/documents` con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) la respuesta es 200 con el cuerpo de `document-api/invoice-f-2026-001.response.json` salvo `processing.sizeBytes`, `processing.durationMillis`, `llm.calls[*].latencyMillis` y `llm.totalLatencyMillis`, que son enteros ≥ 0
- **Y** el servidor falso ha recibido 2 peticiones: la primera con `model` `"claude-haiku-5-5"` y `system` igual a `prompts/classification/v1.md`, y la segunda con `model` `"claude-opus-5-5"` y `system` igual a `prompts/invoice/v1.md`
- **Y** ni el cuerpo ni la salida capturada contienen `"sk-ant-test-0000"` ni `"Concepto"`, y la salida capturada no contiene `"F-2026/001"`
