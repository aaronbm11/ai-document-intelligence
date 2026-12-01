## MODIFIED Requirements

### Requirement: Errores como Problem Details
Las respuestas de error 400, 404, 405, 406, 413, 415, 422, 500 y 502/503/504 DEBEN (MUST) tener `Content-Type`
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
- **CUANDO** (WHEN) se envía `GET /api/documents` sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 405 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:method-not-allowed"`, `instance` `"/api/documents"`, `title` `"Método no permitido"` y `detail` `"El método HTTP no está permitido en esta ruta."`
- **Y** la cabecera `Allow` es `"POST"`

#### Scenario: Formato de respuesta no admitido sin llamar al LLM
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía el PDF de la factura en la parte `file` con la cabecera `Accept: application/xml` y sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 406 con `Content-Type` `application/problem+json`, `type` `"urn:docintel:problem:not-acceptable"`, `instance` `"/api/documents"`, `title` `"Formato de respuesta no admitido"` y `detail` `"La API solo puede responder con application/json."`
- **Y** el clasificador falso y el extractor falso registran 0 invocaciones

#### Scenario: Ningún error sale con el formato por defecto de Spring
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envían, por separado, `GET /api/inexistente`, `GET /api/documents` y el PDF de la factura con `Accept: application/xml`
- **ENTONCES** (THEN) ningún cuerpo tiene `type` `"about:blank"` ni contiene `"Not Found"`, `"Method Not Allowed"`, `"Not Acceptable"`, `"NoResourceFoundException"` ni `"HttpRequestMethodNotSupportedException"`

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

## ADDED Requirements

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

#### Scenario: Respuesta 200 en inglés
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se envía el PDF de la factura con `Accept-Language: en-US,en;q=0.9`
- **ENTONCES** (THEN) la respuesta es 200 con `Content-Language` `"en"`
- **Y** alguno de los valores de `Vary` es `"Accept-Language"`

#### Scenario: Error sin cabecera
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `POST /api/documents` con `Content-Type` `application/json` y sin `Accept-Language`
- **ENTONCES** (THEN) la respuesta es 415 con `Content-Language` `"es"` y alguno de los valores de `Vary` es `"Accept-Language"`

#### Scenario: Idioma no admitido
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envía `GET /api/inexistente` con `Accept-Language: fr-FR`
- **ENTONCES** (THEN) la respuesta es 404 con `Content-Language` `"es"` y `title` `"Recurso no encontrado"`

### Requirement: Tablas de mensajes es y en
`messages.properties` (es, tabla por defecto) y `messages_en.properties` (en) DEBEN (MUST) estar en UTF-8 y tener
exactamente las mismas claves, ninguna con texto en blanco: `problem.<slug>.title` y `.detail` de los 22 `type`,
`finding.<CODE>` por cada `FindingCode` y `warning.<CODE>` por cada `WarningCode`. Las plantillas `finding.*` y
`warning.*` NO DEBEN contener `'`.

#### Scenario: Mismas claves y ningún texto en blanco
- **DADO** (GIVEN) `messages.properties` y `messages_en.properties` leídos como UTF-8
- **CUANDO** (WHEN) se comparan sus claves
- **ENTONCES** (THEN) los dos conjuntos de claves son iguales y tienen 2 × 22 + `FindingCode.values().length` + `WarningCode.values().length` (61 hoy) elementos
- **Y** ningún valor de ninguna de las dos tablas es vacío ni está formado solo por espacios en blanco

#### Scenario: Una clave por cada type y por cada código
- **DADO** (GIVEN) las dos tablas de mensajes
- **CUANDO** (WHEN) se buscan las claves de los 22 `type` de la tabla de textos del diseño de `add-api-i18n`, de cada valor de `FindingCode` y de cada valor de `WarningCode`
- **ENTONCES** (THEN) cada tabla tiene `problem.<slug>.title` y `problem.<slug>.detail` para los 22 slugs, `finding.<CODE>` para los 11 códigos de hallazgo y `warning.<CODE>` para los 6 códigos de aviso
- **Y** cada `title` y cada `detail` son exactamente los de la tabla de textos de su idioma

#### Scenario: Plantillas que conservan sus argumentos
- **DADO** (GIVEN) cada plantilla `finding.<CODE>` y `warning.<CODE>` de las dos tablas, y `argumentCount()` de su código
- **CUANDO** (WHEN) se formatea con `MessageFormat` en su idioma y los argumentos de muestra `"«arg0»"`, `"«arg1»"`, … hasta `argumentCount()`
- **ENTONCES** (THEN) el texto resultante contiene cada argumento de muestra literalmente y no contiene `"{"`
- **Y** ninguna plantilla contiene el carácter `'`

#### Scenario: Caracteres no ASCII
- **DADO** (GIVEN) el `MessageSource` de un `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las propiedades de `application.properties`
- **CUANDO** (WHEN) se resuelve `problem.file-unreadable.detail` con `es` y `finding.CUOTA_IVA_INCOHERENTE` con `en` y los argumentos `["6.00", "5.0000"]`
- **ENTONCES** (THEN) el primero es exactamente `"El PDF está dañado o no se puede leer."`
- **Y** el segundo es exactamente `"The VAT amount (6.00) does not match base × rate / 100 (5.0000)."`

#### Scenario: Configuración del MessageSource
- **DADO** (GIVEN) un `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las propiedades de `application.properties`
- **CUANDO** (WHEN) arranca el contexto
- **ENTONCES** (THEN) las propiedades `spring.messages.encoding`, `spring.messages.fallback-to-system-locale` y `spring.messages.always-use-message-format` valen `"UTF-8"`, `"false"` y `"false"`
- **Y** el `MessageSource` resuelve `problem.invalid-request.detail` con `Locale.of("en")` como exactamente `"The request must be multipart/form-data with the PDF file in the 'file' part."`, con las comillas simples intactas

#### Scenario: El español no depende del idioma del sistema
- **DADO** (GIVEN) el `MessageSource` de un `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las propiedades de `application.properties`, y el idioma por defecto de la JVM cambiado a `Locale.ENGLISH` durante el test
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
- **CUANDO** (WHEN) se envían con `Accept-Language: en`, por separado, `GET /api/inexistente`, `GET /api/documents` y el PDF de la factura con `Accept: application/xml`
- **ENTONCES** (THEN) la primera es 404 con `title` `"Resource not found"` y `detail` `"The requested path does not exist."`
- **Y** la segunda es 405 con `title` `"Method not allowed"`, `detail` `"The HTTP method is not allowed on this path."` y `Allow` `"POST"`
- **Y** la tercera es 406 con `title` `"Response format not acceptable"` y `detail` `"The API can only respond with application/json."`, y el clasificador falso registra 0 invocaciones
- **Y** las tres tienen el mismo `type` e `instance` que sin `Accept-Language` y `Content-Language` `"en"`

### Requirement: Mensajes de hallazgos y avisos en el idioma de la respuesta
El `message` de cada hallazgo y de cada aviso de la respuesta 200 DEBE (MUST) generarse en el idioma de la respuesta
con la plantilla `finding.<CODE>` o `warning.<CODE>` y los `args` del hallazgo o del aviso, insertados literalmente,
sin formato numérico ni de fecha por idioma. NO DEBE contener `ProcessingWarning.message` ni el detalle del OCR.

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
El idioma NO DEBE (MUST NOT) cambiar códigos, valores de enumerados, `type` URN, nombres de campos JSON, rutas,
valores extraídos, citas, `rawValue`, argumentos ni `classification.reason`, que es texto generado por el modelo y
DEBE devolverse tal cual. Solo cambian `title`, `detail` y los `message` de hallazgos y avisos.

#### Scenario: Mismo cuerpo salvo los mensajes
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total` `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`, y un PDF de 2 páginas: la 1 con las líneas de la factura y la 2 escaneada con el OCR falso respondiendo `UNAVAILABLE`
- **CUANDO** (WHEN) se envía ese PDF sin `Accept-Language` y otra vez con `Accept-Language: en`
- **ENTONCES** (THEN) los dos cuerpos son iguales, en comparación JSON estricta, tras quitar `processing.durationMillis` y la clave `message` de cada elemento de `validation.findings` y de `processing.warnings`
- **Y** en la respuesta en inglés `classification.reason` es `"Contiene 'FACTURA Nº F-2026/001'"`, `validation.findings[0].code` es `"TOTAL_INCOHERENTE"`, `validation.findings[0].path` es `"total"` y `extraction.fields.total` es `{"value": "180.00", "page": 1, "quote": "TOTAL 181,50"}`

#### Scenario: Motivo de un documento no soportado
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[UNSUPPORTED]` y motivo `"Contrato de arrendamiento, no es factura ni albarán"`
- **CUANDO** (WHEN) se envía un PDF generado de 1 página con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"` y `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 200 con `status` `"UNSUPPORTED"`, `outcome` `"UNSUPPORTED"` y `classification` `{"candidates": ["UNSUPPORTED"], "reason": "Contrato de arrendamiento, no es factura ni albarán"}`

#### Scenario: Extensiones de los errores sin traducir
- **DADO** (GIVEN) la API de prueba y un PDF generado cifrado con contraseña de usuario `"secreta"`
- **CUANDO** (WHEN) se envía con `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta es 422 con `type` `"urn:docintel:problem:file-encrypted"`, `code` `"ENCRYPTED"`, `title` `"Password-protected PDF"` y `detail` `"The PDF requires a password to be opened."`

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
