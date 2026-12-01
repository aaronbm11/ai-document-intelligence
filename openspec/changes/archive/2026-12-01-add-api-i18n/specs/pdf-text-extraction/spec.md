## ADDED Requirements

### Requirement: Argumentos de los avisos
Cada aviso DEBE (MUST) llevar `args`: `[página]` en los `OCR_*`, `[página, max-image-pixels, 150]` en
`OCR_PAGE_TOO_LARGE` y `[]` en `NO_TEXT_IN_DOCUMENT`, como enteros en decimal sin separadores. Cada `WarningCode`
declara su número de argumentos y el aviso rechaza otra lista. `args` NO DEBE llevar el detalle del OCR ni de una
excepción, que sigue solo en `message`.

#### Scenario: Aviso de OCR con su página
- **DADO** (GIVEN) el PDF de 3 páginas con la página 2 escaneada y un OCR falso que devuelve el estado `UNAVAILABLE` con el detalle `"tesseract no encontrado"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) hay un único aviso, con código `OCR_UNAVAILABLE`, página `2` y argumentos `["2"]`
- **Y** su `message` sigue conteniendo `"tesseract no encontrado"`

#### Scenario: Fallo del OCR por excepción
- **DADO** (GIVEN) un PDF generado de 2 páginas escaneadas y un OCR falso que lanza `IllegalStateException("fallo del motor")` en la página 1 y devuelve `"TOTAL 181,50"` en la página 2
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) hay un único aviso, con código `OCR_FAILED`, página `1` y argumentos exactamente `["1"]`
- **Y** ningún argumento contiene `"IllegalStateException"` ni `"fallo del motor"`

#### Scenario: Página demasiado grande con sus límites
- **DADO** (GIVEN) un PDF generado de 2 páginas: la 1 con texto `"Factura F-2026/001"` y la 2 de 14 400 × 14 400 puntos con solo una imagen; y un OCR falso
- **CUANDO** (WHEN) se procesa con la configuración por defecto
- **ENTONCES** (THEN) hay un único aviso, con código `OCR_PAGE_TOO_LARGE`, página `2` y argumentos `["2", "40000000", "150"]`

#### Scenario: Documento sin texto
- **DADO** (GIVEN) un PDF generado de 2 páginas en blanco y un OCR falso que devuelve `UNAVAILABLE`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) los argumentos de los avisos son, en orden, `["1"]` (`OCR_UNAVAILABLE`), `["2"]` (`OCR_UNAVAILABLE`) y `[]` (`NO_TEXT_IN_DOCUMENT`)

#### Scenario: Número de argumentos por código
- **DADO** (GIVEN) el enumerado `WarningCode`
- **CUANDO** (WHEN) se consulta `argumentCount()` de cada valor
- **ENTONCES** (THEN) es 1 para `OCR_UNAVAILABLE`, `OCR_FAILED`, `OCR_TIMEOUT` y `OCR_NO_TEXT`, 3 para `OCR_PAGE_TOO_LARGE` y 0 para `NO_TEXT_IN_DOCUMENT`

#### Scenario: Argumentos no válidos
- **DADO** (GIVEN) el código `OCR_FAILED` con página `3` y el mensaje `"El OCR falló en la página 3"`
- **CUANDO** (WHEN) se intenta construir el aviso, por separado, con argumentos `null`, `[]`, `["3", "x"]`, `[null]` y `["4"]`
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en todos los casos, también en `["4"]` porque el primer argumento no es la página

#### Scenario: Copia inmutable de los argumentos
- **DADO** (GIVEN) una lista mutable `["3"]`
- **CUANDO** (WHEN) se construye con ella un aviso `OCR_FAILED` de la página 3, después se cambia el elemento de la lista original a `"9"` y se intenta añadir un elemento a `args()`
- **ENTONCES** (THEN) `args()` sigue siendo `["3"]` y añadir falla con `UnsupportedOperationException`

### Requirement: Registro del detalle de los avisos
`PdfTextExtractor` DEBE (MUST) registrar cada aviso en una sola línea WARN en español con código, página y
detalle: el del OCR, recortado a 500 caracteres y con los saltos de línea cambiados por espacios, o el nombre simple
de la clase de la excepción capturada. NO DEBE registrar texto de las páginas, nombre del fichero, mensajes de las
excepciones que captura `PdfTextExtractor`, trazas ni secretos.

#### Scenario: Detalle del OCR en el log
- **DADO** (GIVEN) el PDF de 3 páginas con la página 2 escaneada, un OCR falso que devuelve `UNAVAILABLE` con el detalle `"tesseract no encontrado"` y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se procesa con el nombre `"factura-cliente-secreto.pdf"`
- **ENTONCES** (THEN) la salida capturada contiene una línea con `"OCR_UNAVAILABLE"`, `"página=2"` y `"tesseract no encontrado"`
- **Y** no contiene `"factura-cliente-secreto"`, `"Factura F-2026/001"` ni `"Gracias por su confianza"`

#### Scenario: Detalle largo recortado
- **DADO** (GIVEN) un PDF generado de 1 página escaneada, un OCR falso que devuelve `FAILED` con el detalle `"Failed loading language 'spa'"` seguido, sin separador, de 2 000 caracteres `"x"`, y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada contiene `"OCR_FAILED"` y `"Failed loading language 'spa'"`
- **Y** no contiene ninguna secuencia de más de 500 caracteres `"x"` consecutivos

#### Scenario: Excepción del OCR sin su mensaje
- **DADO** (GIVEN) un PDF generado de 1 página escaneada, un OCR falso que lanza `IllegalStateException("fallo con F-2026/001")` y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada contiene `"OCR_FAILED"` e `"IllegalStateException"`
- **Y** no contiene `"F-2026/001"` ni `"\tat "`

#### Scenario: Avisos sin página ni detalle
- **DADO** (GIVEN) un PDF generado de 2 páginas en blanco, un OCR falso que devuelve `UNAVAILABLE` sin detalle y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada tiene exactamente 3 líneas WARN de avisos del procesado: `OCR_UNAVAILABLE` con `"página=1"`, `OCR_UNAVAILABLE` con `"página=2"` y `NO_TEXT_IN_DOCUMENT`
- **Y** ninguna de las tres contiene `"detalle="` y la última no contiene `"página="`

#### Scenario: Detalle de varias líneas en una sola línea
- **DADO** (GIVEN) un PDF generado de 1 página escaneada, un OCR falso que devuelve `FAILED` con el detalle `"Error opening data file\nPlease make sure the TESSDATA_PREFIX\r\nis set"` y la captura de la salida
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la salida capturada contiene, en una única línea, `"OCR_FAILED"` y `"Error opening data file Please make sure the TESSDATA_PREFIX is set"`
- **Y** la línea del aviso no contiene `"\r"` y ninguna otra línea de la salida contiene `"TESSDATA_PREFIX"`
