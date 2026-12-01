# Diseño: add-api-i18n

## Contexto

- `document.api.DocumentApiExceptionHandler` extiende `ResponseEntityExceptionHandler` y resuelve `title` y
  `detail` con `messageSource.getMessage("problem.<slug>.title|detail", null, Locale.of("es"))`. Sin argumentos, el
  texto no pasa por `MessageFormat` (por eso `'file'` sale bien en `problem.invalid-request.detail`).
- `application.properties` fija `spring.messages.fallback-to-system-locale=false`. `messages.properties` tiene las
  38 claves `problem.<slug>.*` de los 19 `type` actuales.
- `DocumentResponseMapper` (estático) copia `Finding.message()` y `ProcessingWarning.message()` a la respuesta.
- `Finding(code, severity, path, message)`: once reglas de `validation.internal` construyen el mensaje en español
  concatenando importes (`toPlainString()`), fechas (`LocalDate.toString()`) y textos del documento. Nadie más lee
  `message`: el log de `DocumentPipeline` solo registra códigos.
- `ProcessingWarning(code, page, message)`: `PdfTextExtractor` construye el mensaje en español y le añade el detalle
  del OCR (`OcrResult.detail()`, que puede ser la salida de error de Tesseract) o el nombre y el mensaje de una
  excepción. Ese texto llega hoy a la respuesta 200.
- `FormatIssue(path, rawValue, page, quote)` no tiene texto propio: no cambia.
- Los códigos de hallazgo están en español (`TOTAL_INCOHERENTE`) y los de aviso en inglés (`OCR_UNAVAILABLE`). Son
  contrato y no cambian.

## Decisiones

### 1. La traducción vive solo en `document.api`; el dominio expone código y argumentos

- `Finding` y `ProcessingWarning` llevan un código y una lista ordenada de argumentos (`List<String> args`). No saben
  nada de idiomas, `Locale`, `MessageSource` ni plantillas.
- `document.api` tiene una clase `ApiMessages` (final, sin anotaciones de Spring, construida con el
  `MessageSource`) con tres operaciones:
  - `problemTitle(slug, locale)` y `problemDetail(slug, locale)`: `getMessage(clave, null, locale)`, sin argumentos.
  - `finding(Finding, locale)`: `getMessage("finding." + code, args, locale)`.
  - `warning(ProcessingWarning, locale)`: `getMessage("warning." + code, args, locale)`.
- `ApiMessages` no es un bean: el advice y el controlador la crean en su constructor a partir del `MessageSource`
  autoconfigurado. Así `@WebMvcTest`, que no carga `@Component` sueltos, la tiene sin configuración extra.
- `DocumentResponseMapper.toResponse(completed, messages, locale)` recibe `ApiMessages` y el idioma.
- Una regla ArchUnit impide que fuera de `com.docintel.document.api..` se use `MessageSource`, `LocaleResolver`,
  `org.springframework.context.i18n..`, `java.text.MessageFormat` o `java.util.ResourceBundle`.

Alternativas descartadas:

- **Que los validadores reciban un `Locale` y devuelvan el texto traducido.** Mete idiomas y ficheros de recursos en
  `validation` y `processing`, y obliga a pasar el idioma por el pipeline, que no lo necesita.
- **Que el dominio guarde una clave de mensaje.** La clave es un detalle de la API; el código ya identifica el
  mensaje y la API deriva la clave (`finding.<CODE>`).
- **Traducir en el frontend a partir del código.** Es posible más adelante, pero la petición es que la API responda
  en el idioma pedido. Los códigos y los argumentos siguen en la respuesta y en el dominio, así que el frontend podrá
  hacerlo si quiere.

### 2. Qué pasa con el `message` actual (confirmado por el usuario)

- **`Finding.message` se elimina** y se sustituye por `args`.
  - El mensaje se reconstruye entero a partir del código y los argumentos: no aporta nada que no esté ya ahí.
  - Mantenerlo duplicaría cada plantilla (en Java y en `messages.properties`), con riesgo de que diverjan.
  - Nadie lo registra en el log ni lo lee fuera de la API.
  - Cambian los tests que miraban el mensaje (`"ES"`, `"31/02/2026"`, `"basura"`): pasan a mirar `args`.
- **`ProcessingWarning.message` se conserva** como texto de diagnóstico en español, y se añade `args`.
  - Lleva el detalle técnico del OCR o de la excepción, que no se puede reconstruir a partir del código y que sirve
    para diagnosticar (por ejemplo, `"tesseract no encontrado"`). La spec vigente de `pdf-text-extraction` lo exige.
  - **La API deja de devolverlo**: genera su propio `message` con `warning.<CODE>` y `args`, sin el detalle técnico.
    Es la misma regla que ya cumplen los Problem Details: no se devuelven nombres ni mensajes de excepciones ni
    salidas de procesos externos.
  - **El detalle se registra en el log, donde nace: en `PdfTextExtractor`**, con un `Logger` SLF4J propio. Cada
    aviso produce una línea WARN en español: `Aviso del procesado: código=<CODE>, página=<n>, detalle=<detalle>`.
    - `detalle` es `OcrResult.detail()` recortado a 500 caracteres (el adaptador ya lo recorta; se recorta otra vez
      por si el motor es otro), con cada secuencia de `\r`/`\n` cambiada por un espacio para que el aviso ocupe una
      sola línea. Ese detalle puede incluir el `e.getMessage()` que el adaptador captura y recorta: se acepta, porque
      es la salida del motor, no del documento.
    - Si la excepción la captura `PdfTextExtractor` (OCR que lanza, renderizado o tamaño de página), el detalle es
      **solo el nombre simple de su clase**, sin su mensaje, igual que la línea ERROR del advice.
    - Sin detalle se omite `detalle=`, y sin página (`NO_TEXT_IN_DOCUMENT`) se omite `página=`.
    - Nunca van el texto de las páginas, el nombre del fichero (que `process` recibe), trazas ni secretos. El entorno
      de Tesseract ya no lleva claves, así que su salida de error no puede contenerlas.
    - Por qué en `processing` y no en el pipeline: el detalle se pierde en cuanto el aviso sale de `processing` si no
      se registra; cualquier otro llamador de `PdfTextExtractor` lo tendría también; y el requisito vigente del
      pipeline fija **una** línea por documento, que no cambia.
    - `ProcessingWarning.message` se mantiene para el dominio y sus tests; el log no lo copia tal cual porque puede
      llevar el mensaje de una excepción.

### 3. Argumentos: cadenas canónicas, iguales en los dos idiomas (confirmado por el usuario)

Los argumentos son `String`, ya formateados en el dominio y sin depender del idioma:

| Dato | Formato | Ejemplo |
|------|---------|---------|
| Importe, cantidad, tipo o cualquier `BigDecimal` | `toPlainString()`, con la escala que tenga | `"181.50"`, `"5.0000"`, `"-2"` |
| Fecha | `LocalDate.toString()` (ISO 8601) | `"2026-11-27"` |
| Número de página o límite entero | decimal, sin separadores de miles | `"2"`, `"40000000"` |
| Texto del documento (`rawValue`, `taxId`) | tal cual | `"31/02/2026"`, `"12'5 {0}"` |

Por qué cadenas y no `BigDecimal`, `LocalDate` o `Integer`:

- `MessageFormat` formatea los `Number` con `NumberFormat.getInstance(locale)`: agrupa miles (`40.000.000` en es,
  `40,000,000` en en) y redondea a 3 decimales (`0.0001` → `0`). Las fechas también se formatearían por idioma. Con
  `String`, el argumento se inserta tal cual.
- Los importes del mensaje coinciden así con los del JSON (`extraction.fields.total.value` es `"180.00"`), que ya
  usa `toPlainString()`. Un importe `180,00` en el mensaje en español y `180.00` en el campo confundiría más que
  ayudaría.
- El formato por idioma es un problema de presentación que resolverá el frontend con los valores tipados del JSON.
  Queda fuera.
- `MessageFormat` no vuelve a interpretar los argumentos: un `rawValue` con `'` o `{0}` sale literal.

Cada código declara su número de argumentos (`FindingCode.argumentCount()`, `WarningCode.argumentCount()`). Los
records rechazan una lista de otro tamaño, `null` o con elementos `null`, y guardan una copia inmutable. En los avisos
con página, `args[0]` es la página en decimal y el record lo comprueba.

**Argumentos y plantillas de los hallazgos** (`finding.<CODE>`):

| Código | `args` | es | en |
|--------|--------|----|----|
| `CAMPO_OBLIGATORIO_AUSENTE` | — | Falta el campo obligatorio. | The required field is missing. |
| `FORMATO_INVALIDO` | `rawValue` | Valor con formato no válido: "{0}". | Value with an invalid format: "{0}". |
| `SIN_RESPALDO` | — | La cita no aparece en el texto de la página indicada. | The quote does not appear in the text of the stated page. |
| `NIF_INVALIDO` | `taxId` | Identificador fiscal no válido: "{0}". | Invalid tax ID: "{0}". |
| `SUMA_LINEAS_INCOHERENTE` | suma de líneas, importe comparado | La suma de las líneas ({0}) no coincide con el importe del campo ({1}). | The sum of the lines ({0}) does not match the amount of the field ({1}). |
| `TOTAL_INCOHERENTE` | total, base + IVA − IRPF | El total ({0}) no coincide con base + IVA − IRPF ({1}). | The total ({0}) does not match base + VAT − withholding ({1}). |
| `CUOTA_IVA_INCOHERENTE` | cuota, base × tipo / 100 | La cuota ({0}) no coincide con base × tipo / 100 ({1}). | The VAT amount ({0}) does not match base × rate / 100 ({1}). |
| `VENCIMIENTO_ANTERIOR_A_EMISION` | `dueDate`, `issueDate` | El vencimiento ({0}) es anterior a la emisión ({1}). | The due date ({0}) is before the issue date ({1}). |
| `SIN_LINEAS` | — | El albarán no tiene ninguna línea. | The delivery note has no lines. |
| `CANTIDAD_NO_POSITIVA` | cantidad | La cantidad debe ser mayor que 0: {0}. | The quantity must be greater than 0: {0}. |
| `REGLA_NO_EVALUABLE` | — | No se puede comprobar la coherencia: falta este dato. | The consistency check cannot be performed: this value is missing. |

Notas:

- `SUMA_LINEAS_INCOHERENTE` se usa en la factura (en `taxableBase`) y en el albarán valorado (en `total`). La
  plantilla es una sola y habla del «importe del campo»: el campo concreto ya está en `path`. Así la clave depende
  solo del código.
- `SIN_RESPALDO` no lleva argumentos: la cita y la página pueden ser `null` o estar en blanco, y ya salen en
  `extraction.fields` con la misma ruta. El mensaje actual («… "null" (página null)») no se conserva.
- El valor esperado se pasa con la escala que da el cálculo, igual que hoy: `50.00 × 10 / 100` es `"5.0000"`.

**Argumentos y plantillas de los avisos** (`warning.<CODE>`):

| Código | `args` | es | en |
|--------|--------|----|----|
| `OCR_UNAVAILABLE` | página | OCR no disponible en la página {0}. | OCR is not available on page {0}. |
| `OCR_FAILED` | página | El OCR falló en la página {0}. | OCR failed on page {0}. |
| `OCR_TIMEOUT` | página | El OCR agotó el tiempo en la página {0}. | OCR timed out on page {0}. |
| `OCR_NO_TEXT` | página | El OCR no reconoció texto en la página {0}. | OCR found no text on page {0}. |
| `OCR_PAGE_TOO_LARGE` | página, `maxImagePixels`, `MIN_OCR_DPI` | La página {0} es demasiado grande para renderizarla con {1} píxeles como máximo a {2} DPI o más. | Page {0} is too large to render with at most {1} pixels at {2} DPI or more. |
| `NO_TEXT_IN_DOCUMENT` | — | Ninguna página del documento tiene texto. | No page in the document has text. |

### 4. `MessageFormat` y las comillas simples

- Las claves `problem.*` se resuelven **sin argumentos** (`args` `null`), así que no pasan por `MessageFormat` y
  pueden llevar `'` literal (`'file'` en es y en en).
- Las claves `finding.*` y `warning.*` se resuelven con argumentos. Con argumentos, `MessageFormat` trata `'` como
  carácter de escape y se comería `{0}` (`'{0}'` sale literal). Con cero argumentos Spring no aplica `MessageFormat`,
  así que el mismo texto se comportaría distinto según el código.
- Regla: **las plantillas `finding.*` y `warning.*` no contienen el carácter `'`** en ningún idioma. Se escribe
  «does not» en lugar de «doesn't» y se citan los valores con comillas dobles. La prueba de las tablas lo comprueba y,
  además, formatea cada plantilla con argumentos de muestra y comprueba que todos aparecen literalmente.

### 5. Resolución del idioma: `LocaleResolver` propio

`ApiLocaleResolver implements LocaleResolver`, registrado como bean `localeResolver` en una clase de
`document.api` que implementa `WebMvcConfigurer` (así entra también en `@WebMvcTest`). La autoconfiguración de
Spring MVC declara su `localeResolver` con `@ConditionalOnMissingBean`, por lo que el nuestro la sustituye.

Algoritmo:

1. Lee la cabecera `Accept-Language` directamente. Si falta o está en blanco → `es`.
2. `Locale.LanguageRange.parse(cabecera)`. Si lanza `IllegalArgumentException` (cabecera mal formada) → `es`.
3. `Locale.lookup(rangos, [es, en])`, que respeta los pesos, recorta la región (`en-US` → `en`), ignora `*` y
   descarta los rangos con `q=0`. Si no hay coincidencia → `es`.
4. Devuelve `Locale.of("es")` o `Locale.of("en")`, nunca con región. `setLocale` lanza
   `UnsupportedOperationException`.

| `Accept-Language` | Idioma |
|-------------------|--------|
| (ausente) o `""` | es |
| `en`, `EN`, `en-US`, `en-GB, es;q=0.9` | en |
| `es`, `es-ES`, `es-419` | es |
| `fr;q=0.9, en;q=0.8` | en |
| `en;q=0.5, es;q=0.9` | es |
| `fr`, `de-DE`, `*` | es |
| `en;q=0` | es |
| `en;q=abc`, `@@@`, `en-` | es |

Por qué no `AcceptHeaderLocaleResolver` con `supportedLocales` [es, en] y `defaultLocale` es:

- Con la cabecera presente usa `request.getLocale()`, que interpreta el contenedor. Si la cabecera está mal formada,
  Tomcat devuelve el idioma por defecto de la JVM y `MockHttpServletRequest` devuelve `Locale.ENGLISH`. El resultado
  dependería del entorno, y en los tests saldría inglés.
- Con el propio, la regla es la misma en MockMvc, en Tomcat y en cualquier máquina, y se prueba sin servidor.

El controlador y el advice leen el idioma con `LocaleContextHolder.getLocale()`, que `DispatcherServlet` rellena con
nuestro `LocaleResolver` antes de procesar la petición, también cuando la excepción salta al analizar el multipart.
No se usa `WebRequest.getLocale()`, que devuelve el idioma del contenedor. Desaparece la constante `LOCALE` fija del
advice.

### 6. `Content-Language` y `Vary: Accept-Language`

- Se envían en **todas** las respuestas de la API, 200 y errores: `Content-Language` con el idioma resuelto (`es` o
  `en`) y `Vary` con `Accept-Language`.
- Por qué `Content-Language`: el cliente sabe en qué idioma están los textos, también cuando pidió uno no admitido y
  recibe español.
- Por qué `Vary`: el cuerpo cambia según `Accept-Language`. Sin `Vary`, una caché intermedia o la del navegador
  podría servir a un usuario la respuesta en el idioma de otro. Hoy no hay cachés (POST, demo local), pero 404, 405 y
  406 responden a `GET` y la cabecera no cuesta nada.
- Dónde: un filtro `ContentLanguageFilter` (`OncePerRequestFilter`) en `document.api`, que resuelve el idioma con el
  mismo `ApiLocaleResolver` y fija las cabeceras **antes** de pasar la petición a la cadena. Así cubre el controlador,
  el advice y los errores de Spring MVC sin repetir código. `Vary` se añade (`addHeader`) sin borrar otros valores.
- `@WebMvcTest` carga los `Filter`, así que los tests de MockMvc lo incluyen.

### 7. Problem Details para 404, 405 y 406

| Caso | Estado | `type` slug | Cómo se produce |
|------|--------|-------------|-----------------|
| Ruta inexistente (`NoResourceFoundException`, o `NoHandlerFoundException` si algún día se desactiva el manejador de recursos estáticos) | 404 | `not-found` | `handleNoResourceFoundException` y `handleNoHandlerFoundException` sobrescritos |
| Método no admitido en una ruta existente (`HttpRequestMethodNotSupportedException`) | 405 | `method-not-allowed` | `handleHttpRequestMethodNotSupported` sobrescrito; conserva la cabecera `Allow` |
| `Accept` sin `application/json` (`HttpMediaTypeNotAcceptableException`) | 406 | `not-acceptable` | `handleHttpMediaTypeNotAcceptable` sobrescrito |

- `@PostMapping` añade `produces = MediaType.APPLICATION_JSON_VALUE`. Así el 406 lo decide el mapeo de la petición,
  **antes** de invocar al controlador: no se procesa el PDF ni se llama al LLM. Sin `produces`, el 406 saltaría al
  escribir la respuesta, con el coste ya pagado.
- Todas las respuestas del advice, incluidas las de los métodos heredados que sobrescribe (falta la parte, tipo de
  contenido, tamaño, 404, 405 y 406), pasan por `respond()`, que fija `Content-Type: application/problem+json`. No se
  deja que lo decida la negociación de contenido.
- El cuerpo del 406 se escribe como `application/problem+json` aunque el cliente no lo acepte. Spring lo permite
  para `ProblemDetail` y el advice ya fija el `Content-Type` de forma explícita.
- Las demás excepciones que maneja `ResponseEntityExceptionHandler` (parámetros, cuerpo JSON, variables de ruta,
  peticiones asíncronas…) no se pueden provocar con el único endpoint actual y siguen con el tratamiento de Spring.
  Se cubrirán cuando un endpoint nuevo las haga posibles. Por eso el requisito enumera los estados que cubre en lugar
  de decir «toda respuesta de error».

### 8. Textos de los Problem Details

Textos nuevos en español (`messages.properties`):

| `type` slug | `title` | `detail` |
|-------------|---------|----------|
| `not-found` | Recurso no encontrado | La ruta solicitada no existe. |
| `method-not-allowed` | Método no permitido | El método HTTP no está permitido en esta ruta. |
| `not-acceptable` | Formato de respuesta no admitido | La API solo puede responder con application/json. |

Los 19 textos españoles del cambio anterior no cambian.

Textos en inglés (`messages_en.properties`), comparados con igualdad exacta en los tests:

| `type` slug | `title` | `detail` |
|-------------|---------|----------|
| `invalid-request` | Invalid request | The request must be multipart/form-data with the PDF file in the 'file' part. |
| `unsupported-media-type` | Unsupported content type | The request must be sent as multipart/form-data. |
| `file-too-large` | File too large | The file exceeds the maximum allowed size. |
| `file-not-a-pdf` | The file is not a PDF | The file does not start with the %PDF- signature of a PDF document. |
| `file-encrypted` | Password-protected PDF | The PDF requires a password to be opened. |
| `file-unreadable` | Unreadable PDF | The PDF is damaged or cannot be read. |
| `file-no-pages` | PDF without pages | The PDF has no pages. |
| `file-too-many-pages` | Too many pages | The PDF exceeds the maximum number of pages allowed. |
| `llm-not-configured` | LLM provider not configured | The service is not configured: the LLM provider key is missing. |
| `llm-authentication-failed` | Credentials rejected by the LLM provider | The LLM provider rejected the configured credentials. |
| `llm-request-rejected` | Request rejected by the LLM provider | The LLM provider rejected the request. |
| `llm-rate-limited` | LLM provider rate limit | The LLM provider has reached its request limit. Try again later. |
| `llm-provider-unavailable` | LLM provider unavailable | The LLM provider is not available. Try again later. |
| `llm-timeout` | LLM provider timeout | The LLM provider did not respond in time. Try again later. |
| `llm-truncated` | Incomplete LLM response | The LLM provider response was cut off before it finished. |
| `llm-refused` | The LLM refused the document | The model refused to process the document. |
| `llm-empty-response` | Empty LLM response | The LLM provider returned an empty response. |
| `llm-invalid-response` | Invalid LLM response | The LLM provider response does not have the expected format. |
| `internal-error` | Internal error | Internal error while processing the document |
| `not-found` | Resource not found | The requested path does not exist. |
| `method-not-allowed` | Method not allowed | The HTTP method is not allowed on this path. |
| `not-acceptable` | Response format not acceptable | The API can only respond with application/json. |

Solo cambian `title` y `detail`. `type`, `status`, `instance`, las extensiones (`code`, `stage`, `reason`,
`retryable`) y las cabeceras (`Retry-After`, `Allow`) son idénticos en los dos idiomas.

### 9. Tablas de mensajes

- `src/main/resources/messages.properties` (es, tabla por defecto) y `messages_en.properties` (en), en UTF-8
  (`spring.messages.encoding` vale `UTF-8` por defecto en Spring Boot; se deja explícito en `application.properties`
  para que no dependa de ese valor).
- `spring.messages.always-use-message-format=false` también se deja explícito (es el valor por defecto): garantiza
  que las claves `problem.*`, resueltas sin argumentos, no pasan por `MessageFormat` y conservan `'file'`.
- Los tests de las tablas usan el `MessageSource` de la aplicación, no uno construido a mano: un
  `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y las propiedades de `application.properties`.
  Así comprueban también `encoding`, `fallback-to-system-locale` y `always-use-message-format`.
- No hay `messages_es.properties`: el español es la tabla base. Con `fallback-to-system-locale=false`, `es` cae en
  la tabla base aunque la JVM esté en inglés. Sin esa propiedad, en una JVM en inglés, `es` acabaría en
  `messages_en.properties`.
- Claves: `problem.<slug>.title` y `problem.<slug>.detail` para los 22 `type`, `finding.<CODE>` para cada
  `FindingCode` y `warning.<CODE>` para cada `WarningCode`: 2 × 22 + `FindingCode.values().length` + `WarningCode.values().length` (61 hoy) claves en cada tabla. Los tests calculan la
  cifra con esa fórmula, para no tener que tocarlos al añadir un código.
- Si faltara una clave en `messages_en.properties`, Spring caería en silencio en el texto español. Por eso la prueba
  de paridad exige exactamente las mismas claves en las dos tablas.

### 10. Logs

- Siempre en español, como hoy, sean cuales sean `Accept-Language` y el idioma de la respuesta. Ningún log usa
  `MessageSource` ni el idioma de la petición.
- Por qué un único idioma: los logs son para quien opera la demo, se buscan por texto y no deben cambiar según quién
  haga la petición.
- El log del pipeline y la línea ERROR del advice no cambian. Se añade la línea WARN de cada aviso en
  `PdfTextExtractor` (decisión 2), también en español.

### 11. Lo que no se traduce

| Elemento | Motivo |
|----------|--------|
| Códigos (`NOT_A_PDF`, `TOTAL_INCOHERENTE`, `OCR_UNAVAILABLE`, `RATE_LIMITED`…) y valores de enumerados (`VALID`, `INVOICE`, `CLASSIFICATION`…) | Son contrato: el cliente decide con ellos. |
| `type` URN | Identificador estable (RFC 9457). |
| Nombres de campos JSON y rutas (`path`, `issuer.taxId`) | Contrato. |
| Valores extraídos, citas, `rawValue` y argumentos | Son datos del documento o calculados, no texto nuestro. |
| `classification.reason` | Texto generado por el modelo. Se devuelve tal cual y suele estar en español porque el prompt está en español. Los prompts no cambian. Se documenta en el Javadoc de `DocumentResponse.Classification`. |

### 12. Tests

- Los tests actuales con textos exactos en español (`ProblemTexts`, `DocumentControllerTest`, los de servidor
  real) **no cambian**: no envían `Accept-Language`, así que reciben español.
- `ProblemTexts` añade la tabla inglesa (`ProblemTexts.EN`) con los 22 `type`, y la tabla española pasa a 22.
- `ProblemMessagesTest` se amplía a la prueba de las dos tablas (paridad, textos no vacíos, cobertura de códigos,
  plantillas y UTF-8).
- `ApiLocaleResolverTest`: la tabla de la decisión 5 sin Spring, con `MockHttpServletRequest`.
- Escenarios en inglés con MockMvc para una muestra: 400, 413, 415, 422 `UNREADABLE`, 502 `REFUSED`, 503
  `RATE_LIMITED`, 504 `TIMEOUT`, 500, 404, 405 y 406; un hallazgo con argumentos y un aviso con página.
- Un escenario con Tomcat real (`RealServerMultipartTest`) comprueba la cabecera en inglés y la mal formada.
- Ningún test llama al LLM real: se usan `FakeDocumentClassifier`, `FakeDocumentExtractor`, `FakeOcrEngine` y, en
  los de contexto completo, `FakeAnthropicApi`. No hace falta prueba real: no cambian prompts ni llamadas.

## Riesgos

- **El bean `localeResolver` no entra en `@WebMvcTest`.** Se declara en una clase `WebMvcConfigurer` para que sí
  entre. La tarea 2 lo comprueba con un test que pide inglés en `DocumentControllerTest`.
- **`Content-Language` borrado o duplicado** por el contenedor o por Spring. El filtro lo fija antes de la cadena y
  los escenarios lo comprueban con MockMvc y con Tomcat real.
- **Un `'` en una plantilla nueva.** Lo detecta la prueba de las tablas.
- **Una clave en una sola tabla.** Lo detecta la prueba de paridad; sin ella, Spring caería en silencio en el español.
- **Cambio de contrato en `processing.warnings[*].message`:** deja de llevar el detalle técnico del OCR. El frontend
  todavía no existe y el código y la página siguen en la respuesta.
