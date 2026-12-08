## RENAMED Requirements

- FROM: `### Requirement: Estados de negocio con 200`
- TO: `### Requirement: Estados de negocio sin error HTTP`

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
- **Y** el cuerpo, sin la clave `id`, es igual en comparación JSON estricta a
  `document-api/invoice-f-2026-001.response.json`, salvo dos campos:
  - `processing.sizeBytes`, que es el tamaño del PDF enviado;
  - `processing.durationMillis`, que es un entero ≥ 0
- **Y** el cuerpo tiene `status` `"VALID"`, `outcome` `"EXTRACTED"`, `documentType` `"INVOICE"`,
  `extraction.fields.total` `{"value": "181.50", "page": 1, "quote": "TOTAL 181,50"}` y
  `llm.totalEstimatedCostUsd` `"0.011925"`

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
- **ENTONCES** (THEN) la respuesta es 201 y el cuerpo, sin la clave `id`, es el de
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

### Requirement: Contenido que no se traduce
El idioma NO DEBE (MUST NOT) cambiar:

- los códigos, los valores de enumerados y los `type` URN;
- los nombres de campos JSON y las rutas;
- los valores extraídos, las citas, los `rawValue` y los argumentos;
- `classification.reason`, que es texto generado por el modelo y DEBE devolverse tal cual.

Solo cambian `title`, `detail` y los `message` de hallazgos y avisos.

#### Scenario: Mismo cuerpo salvo los mensajes
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total`
  `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`, y un PDF de 2 páginas: la 1 con las líneas de la factura y
  la 2 escaneada, con el OCR falso respondiendo `UNAVAILABLE`
- **CUANDO** (WHEN) se envía ese PDF sin `Accept-Language` y otra vez con `Accept-Language: en`
- **ENTONCES** (THEN) los dos cuerpos son iguales, en comparación JSON estricta, después de quitar
  `processing.durationMillis` y la clave `message` de cada elemento de `validation.findings` y de
  `processing.warnings`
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

### Requirement: Tablas de mensajes es y en
`messages.properties` (es, tabla por defecto) y `messages_en.properties` (en) DEBEN (MUST) estar en UTF-8 y tener
exactamente las mismas claves, ninguna con texto en blanco:

- `problem.<slug>.title` y `problem.<slug>.detail` de los 23 `type`;
- `finding.<CODE>` por cada `FindingCode`;
- `warning.<CODE>` por cada `WarningCode`.

Las plantillas `finding.*` y `warning.*` NO DEBEN contener `'`.

#### Scenario: Mismas claves y ningún texto en blanco
- **DADO** (GIVEN) `messages.properties` y `messages_en.properties` leídos como UTF-8
- **CUANDO** (WHEN) se comparan sus claves
- **ENTONCES** (THEN) los dos conjuntos de claves son iguales y tienen
  2 × 23 + `FindingCode.values().length` + `WarningCode.values().length` elementos (63 hoy)
- **Y** ningún valor de ninguna de las dos tablas está vacío ni formado solo por espacios en blanco

#### Scenario: Una clave por cada type y por cada código
- **DADO** (GIVEN) las dos tablas de mensajes
- **CUANDO** (WHEN) se buscan las claves de los 23 `type` (los 22 de la tabla de textos del diseño de `add-api-i18n`
  más `document-not-found` de la decisión 7 del diseño de `add-persistence-docker`), de cada valor de `FindingCode` y
  de cada valor de `WarningCode`
- **ENTONCES** (THEN) cada tabla tiene:
  - `problem.<slug>.title` y `problem.<slug>.detail` para los 23 slugs;
  - `finding.<CODE>` para los 11 códigos de hallazgo;
  - `warning.<CODE>` para los 6 códigos de aviso
- **Y** cada `title` y cada `detail` son exactamente los de la tabla de textos de su idioma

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

## ADDED Requirements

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
subida de ese documento. Los mensajes de hallazgos y avisos DEBEN generarse en el idioma de la petición. NO DEBE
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

### Requirement: Métodos de la ruta de un documento
La ruta `/api/documents/{id}` DEBE (MUST) admitir solo `GET` con respuesta `application/json`. Otro método DEBE dar
405 `method-not-allowed` con `Allow: GET`, y un `Accept` sin `application/json` DEBE dar 406 `not-acceptable`. La
ruta `/api/documents` DEBE seguir dando 405 con `Allow: POST` a `GET`.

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

#### Scenario: La colección sigue sin GET
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `GET /api/documents`
- **ENTONCES** (THEN) la respuesta es 405 con la cabecera `Allow` `"POST"`
