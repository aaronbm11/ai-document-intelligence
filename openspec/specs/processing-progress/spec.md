# processing-progress Specification

## Purpose

Define los avisos en directo del procesado de un PDF: qué pasos se avisan y cuándo, y el flujo de eventos (SSE) con el que
`POST /api/documents` los envía, junto con el documento o el error final. En sus escenarios:

- «el pipeline de prueba», «el PDF de la factura» y los metadatos son los de `document-pipeline`; «el servicio de prueba»,
  el de `document-persistence`; «la API de prueba» y «la factura completa», los de `document-api`;
- los clasificadores y extractores falsos dan como modelo el de sus metadatos, o ninguno si no los tienen;
- **«pedir el flujo»** es enviar el PDF a `POST /api/documents`, en la parte `file`, con `Accept: text/event-stream`;
- **«el servidor real»** es la aplicación arrancada en un puerto aleatorio, con PostgreSQL de Testcontainers con las
  tablas vacías y un clasificador y un extractor falsos `@Primary`. Nunca llama al LLM real.

El cliente ignora los comentarios SSE (líneas que empiezan por `:`) y los eventos, pasos y campos que no conoce. Un flujo que
termina sin evento `document` ni `error` es un corte de conexión: no dice si el documento se ha guardado.

## Requirements

### Requirement: Avisos de los pasos del procesado
`DocumentPipeline.process` y `DocumentService.submit` DEBEN (MUST) admitir un `ProgressListener` y avisarle en orden, justo
antes de empezar cada paso: lectura del PDF, OCR de cada página, clasificación, extracción y validación. NO DEBEN avisar de
un paso que no ocurre. El resultado DEBE ser el mismo con y sin avisos.

#### Scenario: Pasos de una factura
- **DADO** (GIVEN) el servicio de prueba con la factura completa y un `ProgressListener` que anota cada aviso y las
  invocaciones que llevan el clasificador y el extractor falsos en ese momento
- **CUANDO** (WHEN) se sube el PDF de la factura
- **ENTONCES** (THEN) los avisos son, en orden y con las invocaciones de clasificador y extractor:
  - `PdfReading`, con 0 y 0;
  - `Classification` con `anthropic` y `claude-haiku-5-5`, con 0 y 0;
  - `Extraction` con `INVOICE`, `anthropic` y `claude-opus-5-5`, con 1 y 0;
  - `Validation`, con 1 y 1
- **Y** el resultado es `Created` con estado `VALID`

#### Scenario: Documentos que no pasan por todos los pasos
- **DADO** (GIVEN) el pipeline de prueba y un `ProgressListener` que anota los avisos
- **CUANDO** (WHEN) se procesan, por separado:
  - los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00`;
  - un PDF con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"` clasificado como `[UNSUPPORTED]`;
  - un PDF con `"ALBARÁN-FACTURA Nº 77"` clasificado como `[INVOICE, DELIVERY_NOTE]`;
  - el PDF de la factura con un extractor falso que lanza `TIMEOUT`
- **ENTONCES** (THEN) los avisos son, respectivamente:
  - `PdfReading`;
  - `PdfReading` y `Classification`;
  - `PdfReading` y `Classification`;
  - `PdfReading`, `Classification` y `Extraction`

#### Scenario: Duplicado sin pasos
- **DADO** (GIVEN) el servicio de prueba con la factura completa y el PDF de la factura ya subido
- **CUANDO** (WHEN) se suben otra vez los mismos bytes con un `ProgressListener` que anota los avisos
- **ENTONCES** (THEN) el resultado es `Duplicate` y no hay ningún aviso

### Requirement: Aviso de cada página con OCR
El aviso del OCR DEBE (MUST) darse antes de renderizar cada página que se va a reconocer, con su número en el documento y el
total de páginas. NO DEBE darse para las páginas con texto nativo útil ni para las demasiado grandes, que no llegan al OCR.

#### Scenario: Una página escaneada entre páginas nativas
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[UNSUPPORTED]` y un PDF de 3 páginas con solo
  la 2 escaneada
- **CUANDO** (WHEN) se procesa con un `ProgressListener` que anota los avisos
- **ENTONCES** (THEN) los avisos son `PdfReading`, `Ocr` con página `2` de `3` y `Classification`

#### Scenario: Páginas en blanco sin LLM
- **DADO** (GIVEN) el pipeline de prueba y un PDF generado de 2 páginas en blanco
- **CUANDO** (WHEN) se procesa con un `ProgressListener` que anota los avisos
- **ENTONCES** (THEN) los avisos son `PdfReading`, `Ocr` con página `1` de `2` y `Ocr` con página `2` de `2`

#### Scenario: Página demasiado grande para el OCR
- **DADO** (GIVEN) un `PdfTextExtractor` con la configuración por defecto y un PDF de 2 páginas: la 1 con texto
  `"Factura F-2026/001"` y la 2 de 14 400 × 14 400 puntos con solo una imagen
- **CUANDO** (WHEN) se procesa con un `OcrListener` que anota los avisos
- **ENTONCES** (THEN) no hay ningún aviso y la página 2 tiene el aviso del procesado `OCR_PAGE_TOO_LARGE`

### Requirement: Modelo que va a trabajar
`DocumentClassifier` y `DocumentExtractor` DEBEN (MUST) decir, sin llamar al proveedor, el proveedor y el modelo que tienen
configurados, o ninguno si no lo saben. Los adaptadores de Claude DEBEN dar `anthropic` y el modelo de su configuración,
también sin clave.

#### Scenario: Modelos configurados de Claude
- **DADO** (GIVEN) los adaptadores de Claude sin clave, una vez con la configuración por defecto y otra con
  `docintel.extraction.claude.model=claude-sonnet-5-5` y
  `docintel.extraction.claude.classification.model=claude-opus-5-5`
- **CUANDO** (WHEN) se pide su modelo al clasificador y al extractor
- **ENTONCES** (THEN) por defecto son `anthropic` `claude-haiku-5-5` y `anthropic` `claude-opus-5-5`
- **Y** con las propiedades cambiadas son `anthropic` `claude-opus-5-5` y `anthropic` `claude-sonnet-5-5`

#### Scenario: Datos del modelo en blanco
- **DADO** (GIVEN) por separado el proveedor `" "` con el modelo `"claude-opus-5-5"`, y el proveedor `"anthropic"` con el
  modelo `null`
- **CUANDO** (WHEN) se construye `LlmModel`
- **ENTONCES** (THEN) las dos construcciones fallan con un error de argumento inválido

### Requirement: Fallo de quien escucha
Si el `ProgressListener` lanza una excepción, el procesado DEBE (MUST) seguir y dar el mismo resultado. El pipeline DEBE
dejar de avisarle y registrar una única línea WARN con el nombre de la clase de la excepción, sin su mensaje ni su traza.

#### Scenario: Excepción en el primer aviso
- **DADO** (GIVEN) el servicio de prueba con la factura completa, un `ProgressListener` que lanza siempre
  `IllegalStateException("fallo con F-2026/001")` y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se sube el PDF de la factura
- **ENTONCES** (THEN) el resultado es `Created` con estado `VALID`, y el `ProgressListener` registra 1 invocación
- **Y** la salida capturada contiene `"IllegalStateException"` una sola vez y no contiene `"F-2026/001"` ni `"\tat "`

### Requirement: Formato del flujo de eventos
El flujo DEBE (MUST) responder 200 con `Content-Type` `text/event-stream`, `Cache-Control: no-store` y las cabeceras de
idioma. Cada evento DEBE tener una línea `event:` con `step`, `document` o `error`, una única línea `data:` con JSON en UTF-8
y una línea en blanco.

#### Scenario: Flujo de una factura nueva
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura
- **ENTONCES** (THEN) la respuesta es 200 con `Content-Type` `text/event-stream`, `Cache-Control` `"no-store"`,
  `Content-Language` `"es"`, `Accept-Language` en `Vary` y sin cabecera `Location`
- **Y** tiene 5 eventos. Los 4 primeros son `step` y sus datos, en comparación JSON estricta, son:
  - `{"step": "PDF_READING"}`;
  - `{"step": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5"}`;
  - `{"step": "EXTRACTION", "documentType": "INVOICE", "provider": "anthropic", "model": "claude-opus-5-5"}`;
  - `{"step": "VALIDATION"}`
- **Y** el último es `document`

### Requirement: Datos de cada paso
Los datos de un evento `step` DEBEN (MUST) tener exactamente estas claves, según el valor de `step`:

- `PDF_READING` y `VALIDATION`: solo `step`;
- `OCR`: `step`, `page` y `pageCount`, los dos últimos como enteros;
- `CLASSIFICATION`: `step`, `provider` y `model`;
- `EXTRACTION`: `step`, `documentType` (`INVOICE` o `DELIVERY_NOTE`), `provider` y `model`.

`provider` y `model` DEBEN ser `null` si no se conocen.

#### Scenario: OCR y modelo desconocido
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[UNSUPPORTED]` sin metadatos
- **CUANDO** (WHEN) se pide el flujo con un PDF de 3 páginas con solo la 2 escaneada
- **ENTONCES** (THEN) los datos de los eventos `step` son, en comparación JSON estricta, `{"step": "PDF_READING"}`,
  `{"step": "OCR", "page": 2, "pageCount": 3}` y `{"step": "CLASSIFICATION", "provider": null, "model": null}`

### Requirement: Evento final con el documento
Si el documento se guarda o ya estaba guardado, el último evento DEBE (MUST) ser `document`, con las claves `created`,
`location` y `document`. `document` DEBE ser el mismo cuerpo que da la respuesta JSON, en el idioma de la petición. En un
documento nuevo, `created` es `true` y `location` es `/api/documents/{id}`; en un duplicado son `false` y `null`.

#### Scenario: Documento nuevo y después duplicado
- **DADO** (GIVEN) la API de prueba con la factura completa
- **CUANDO** (WHEN) se pide el flujo dos veces con el PDF de la factura y después `GET` de la `location` del primero
- **ENTONCES** (THEN) el primer flujo termina en `document` con `created` `true`, `location` `"/api/documents/" + document.id`
  y `document.status` `"VALID"`
- **Y** el segundo tiene un único evento, `document`, con `created` `false`, `location` `null` y el mismo `document.id`
- **Y** el `document` de los dos flujos es igual, en comparación JSON estricta, al cuerpo del `GET`
- **Y** el clasificador falso y el extractor falso registran 1 invocación cada uno

#### Scenario: Documentos sin extracción
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[UNSUPPORTED]`
- **CUANDO** (WHEN) se pide el flujo con un PDF de 2 páginas en blanco y con otro con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"`
- **ENTONCES** (THEN) los dos terminan en `document` con `created` `true` y `document.extraction` `null`, y con
  `document.outcome` `"NO_TEXT"` y `"UNSUPPORTED"`, respectivamente
- **Y** el flujo del PDF en blanco no tiene ningún `step` `CLASSIFICATION`, y ninguno de los dos tiene `EXTRACTION` ni
  `VALIDATION`

#### Scenario: Documento en inglés
- **DADO** (GIVEN) la API de prueba con la factura completa, pero con `total`
  `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura y `Accept-Language: en`
- **ENTONCES** (THEN) la respuesta tiene `Content-Language` `"en"`, y el hallazgo `TOTAL_INCOHERENTE` del evento `document`
  tiene `message` `"The total (180.00) does not match base + VAT − withholding (181.50)."`
- **Y** los eventos `step` son iguales que sin `Accept-Language`

### Requirement: Evento final con el error
Si el procesado falla con el flujo abierto, el último evento DEBE (MUST) ser `error`, con el mismo Problem Details que daría
la respuesta JSON, en el idioma de la petición y con `status` igual al código HTTP que tendría. Un fallo inesperado DEBE dar
`internal-error` con `status` 500 y el mismo registro que la respuesta JSON.

#### Scenario: Fichero que no es PDF
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se pide el flujo con los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00`, y se envían los mismos
  bytes sin `Accept`
- **ENTONCES** (THEN) el flujo responde 200 con dos eventos: `step` `PDF_READING` y `error`
- **Y** los datos de `error` tienen `type` `"urn:docintel:problem:file-not-a-pdf"`, `status` `422`, `code` `"NOT_A_PDF"` e
  `instance` `"/api/documents"`, y son iguales, en comparación JSON estricta, al cuerpo de la segunda respuesta, que es 422

#### Scenario: Tiempo agotado al extraer, en inglés
- **DADO** (GIVEN) la API de prueba con un clasificador falso que devuelve `[INVOICE]` y un extractor falso que lanza `TIMEOUT`
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura y `Accept-Language: en`
- **ENTONCES** (THEN) el último `step` es `EXTRACTION` y le sigue `error` con `type` `"urn:docintel:problem:llm-timeout"`,
  `status` `504`, `title` `"LLM provider timeout"`, `stage` `"EXTRACTION"`, `reason` `"TIMEOUT"` y `retryable` `true`
- **Y** la respuesta no tiene cabecera `Retry-After` y no queda ningún documento guardado

#### Scenario: Excepción inesperada
- **DADO** (GIVEN) la API de prueba con un clasificador falso que lanza `IllegalStateException("fallo interno con F-2026/001")`
  y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura
- **ENTONCES** (THEN) el último evento es `error` con `type` `"urn:docintel:problem:internal-error"`, `status` `500`, `detail`
  `"Error interno al procesar el documento"` y exactamente las claves `type`, `title`, `status`, `detail` e `instance`
- **Y** la salida capturada contiene `"Error interno al procesar la petición: java.lang.IllegalStateException"` y no
  contiene `"F-2026/001"` ni `"\tat "`

### Requirement: Un único evento final
Un flujo que no se corta DEBE (MUST) terminar con exactamente un evento `document` o `error`, después de todos los `step` y
sin nada detrás, también si el procesado lanza un `Error` de Java.

#### Scenario: Error de Java durante la clasificación
- **DADO** (GIVEN) el servidor real con un clasificador falso que lanza `StackOverflowError`
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura y se lee hasta que el servidor lo cierra
- **ENTONCES** (THEN) los eventos son, en orden, `step` `PDF_READING`, `step` `CLASSIFICATION` y `error` con `status` `500` y
  `type` `"urn:docintel:problem:internal-error"`, sin ningún byte después

#### Scenario: Fallo después de guardar
- **DADO** (GIVEN) la API de prueba con la factura completa y un `ReviewRepository` cuyo `find` lanza
  `IllegalStateException("fallo al leer")` solo la primera vez
- **CUANDO** (WHEN) se pide el flujo dos veces con el PDF de la factura
- **ENTONCES** (THEN) el primer flujo tiene los `step` `PDF_READING`, `CLASSIFICATION`, `EXTRACTION` y `VALIDATION` y un único
  `error`, con `status` `500` y `type` `"urn:docintel:problem:internal-error"`, y no contiene `"event: document"`
- **Y** el segundo tiene un único evento, `document`, con `created` `false`
- **Y** el clasificador falso y el extractor falso registran 1 invocación cada uno

### Requirement: Errores antes de abrir el flujo
Los errores de la propia petición DEBEN (MUST) conservar su código HTTP y su `application/problem+json` aunque se pida el
flujo: 400 si falta la parte `file` o el multipart está mal formado, 413 si el fichero supera el límite, 415 si no es
multipart y 406 en las rutas que no tienen flujo.

#### Scenario: Petición no válida pidiendo el flujo
- **DADO** (GIVEN) la API de prueba
- **CUANDO** (WHEN) se envían con `Accept: text/event-stream`, por separado, un `POST /api/documents` multipart con una única
  parte `documento`, otro con `Content-Type` `application/json` y el cuerpo `{}`, y `GET /api/documents`
- **ENTONCES** (THEN) las respuestas son 400 `invalid-request`, 415 `unsupported-media-type` y 406 `not-acceptable`, las tres
  con `Content-Type` `application/problem+json`
- **Y** el clasificador falso registra 0 invocaciones

#### Scenario: Fichero demasiado grande pidiendo el flujo
- **DADO** (GIVEN) la aplicación arrancada en un puerto aleatorio con `docintel.processing.max-file-size=1KB`
- **CUANDO** (WHEN) se pide el flujo con un fichero de 1 025 bytes que empieza por `%PDF-`
- **ENTONCES** (THEN) la respuesta es 413 con `Content-Type` `application/problem+json`, `type`
  `"urn:docintel:problem:file-too-large"` y `code` `"TOO_LARGE"`

### Requirement: Eventos en directo
Cada evento DEBE (MUST) llegar al cliente al empezar su paso, sin esperar a los siguientes. El flujo NO DEBE tener un límite
de duración propio ni estar sujeto al límite asíncrono del servidor.

#### Scenario: Cada paso espera a que el cliente lo haya visto
- **DADO** (GIVEN) el servidor real con la factura completa, donde el clasificador y el extractor esperan, como máximo 10 s, a
  que el test haya leído el evento `step` de su paso, y fallan si no llega
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura y se lee evento a evento
- **ENTONCES** (THEN) el test lee `CLASSIFICATION` antes de que el clasificador responda y `EXTRACTION` antes de que responda
  el extractor
- **Y** el flujo termina en `document` con `created` `true`

#### Scenario: Procesado más largo que el límite asíncrono
- **DADO** (GIVEN) el servidor real con `spring.mvc.async.request-timeout=200ms`, la factura completa y un clasificador que
  tarda 1 s
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura
- **ENTONCES** (THEN) el flujo termina en `document` con `created` `true`

### Requirement: Cliente que se desconecta
Si el cliente cierra la conexión, el procesado DEBE (MUST) terminar y guardar el documento. Cuando una escritura falle, el
servidor DEBE dejar de escribir y registrar una única línea INFO, sin errores ni trazas.

#### Scenario: Desconexión durante la clasificación
- **DADO** (GIVEN) el servidor real con la factura completa, un clasificador que espera a que el test cierre la conexión y la
  captura de la salida estándar y de errores
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura, el test corta la conexión con un RST al leer `CLASSIFICATION` y, cuando
  `SELECT count(*) FROM document` da `1`, vuelve a pedir el flujo con el mismo PDF
- **ENTONCES** (THEN) el segundo flujo tiene un único evento, `document`, con `created` `false` y `document.status` `"VALID"`
- **Y** el clasificador y el extractor registran 1 invocación cada uno
- **Y** la salida capturada desde la primera subida contiene una vez
  `"El cliente cerró el flujo de eventos; el procesado continúa"` y no contiene `"ERROR"`, `"IOException"` ni `"\tat "`

### Requirement: Flujos simultáneos
Varios flujos a la vez NO DEBEN (MUST NOT) esperarse entre sí ni mezclar sus eventos o sus idiomas. El flujo NO DEBE añadir un
límite propio de subidas simultáneas: se aplica el del servidor, como en la respuesta JSON.

#### Scenario: Dos subidas a la vez en dos idiomas
- **DADO** (GIVEN) el servidor real con un clasificador que espera, como máximo 10 s, a tener dos clasificaciones en curso y
  después lanza `TIMEOUT` en las dos
- **CUANDO** (WHEN) se pide a la vez el flujo con el PDF de la factura y `Accept-Language: es`, y con el PDF del albarán y
  `Accept-Language: en`
- **ENTONCES** (THEN) los dos flujos tienen exactamente `PDF_READING`, `CLASSIFICATION` y `error` con `status` `504`
- **Y** el `title` del error es `"Tiempo agotado con el proveedor de LLM"` en el primero y `"LLM provider timeout"`
  en el segundo

### Requirement: Parada con un procesado en curso
Al parar, el servidor DEBE (MUST) esperar hasta 30 s a los flujos en curso, con la base de datos disponible, para que guarden
el documento y envíen su evento final.

#### Scenario: Parada durante la clasificación
- **DADO** (GIVEN) una aplicación propia del test, arrancada como el servidor real, con la factura completa y un clasificador
  que espera a que empiece la parada (`ContextClosedEvent`)
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura y, al leer `CLASSIFICATION`, el test cierra la aplicación
- **ENTONCES** (THEN) el flujo termina en `document` con `created` `true`
- **Y** PostgreSQL tiene 1 fila en `document` con ese `id`

### Requirement: Avisos sin datos del documento
Los eventos `step` y los logs del flujo NO DEBEN (MUST NOT) contener texto del documento, citas, valores extraídos, el motivo
de la clasificación ni el nombre del fichero.

#### Scenario: Factura con un nombre reconocible
- **DADO** (GIVEN) la API de prueba con la factura completa y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se pide el flujo con el PDF de la factura y el nombre `"factura-cliente-secreto.pdf"`
- **ENTONCES** (THEN) ni los eventos `step` ni la salida capturada contienen `"factura-cliente-secreto"`, `"F-2026/001"`,
  `"Suministros Levante SL"` ni `"Contiene '"`
