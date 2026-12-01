# Tareas: add-api-i18n

Ningún test llama a la API real de Anthropic. La API se prueba con MockMvc y `PipelineFakes` (`FakeDocumentClassifier`,
`FakeDocumentExtractor` y `FakeOcrEngine` sobre PDF generados con `TestPdfs`); los tests de contexto completo usan
`FakeAnthropicApi`. No hace falta prueba real: no cambian prompts ni llamadas al LLM.

Cada test nuevo cita su requisito con `// Spec: <capacidad> / Requirement: <nombre> / Scenario: <nombre>`. Los
comandos de Maven se lanzan desde `backend/` con `env -u ANTHROPIC_API_KEY`. Los números de decisión remiten a
`design.md`. Los tests actuales con textos exactos en español **no se modifican**. Solo cambian estos tests
existentes, por el cambio de tipos o de recuento:

- `document/api/ProblemMessagesTest`: `hasSize(19)` pasa a 22 y se amplía (tareas 1.1 y 6.1).
- `document/api/ProblemTexts`: tabla española con 22 `type` y tabla inglesa nueva (tarea 1.1).
- `document/PipelineResultTest:42`: `Finding.of(TOTAL_INCOHERENTE, "total", "total incoherente")` pasa a llevar 2
  argumentos (tarea 5.1).
- `validation/InvoiceValidatorTest` (tarea 5.1):
  - el helper `finding()` (línea 56) construye el `Finding` con `args` del tamaño de su código;
  - los `usingRecursiveFieldByFieldElementComparatorIgnoringFields("message")` (líneas 61, 76 y 428) pasan a
    ignorar `"args"`;
  - las lecturas de `message()` de las líneas 189, 524 y 541 pasan a `args()`: `["ES"]`, `["31/02/2026"]` y, en la
    541, `["\"basura\""]`, porque el `rawValue` de un elemento de `lines` que no es un objeto es su JSON
    (`"\"basura\""`).
- `validation/ValidationReportTest`: `Finding.of(...)` y `new Finding(...)` con argumentos del tamaño correcto
  (tarea 5.1).
- `validation/internal/FormatIssueRuleTest`: comprueba `args()` en lugar de `message()` (tarea 5.1).
- Las construcciones de `ProcessingWarning` en los tests de `processing` (tarea 4.1).

## 1. Tablas de mensajes de los Problem Details

- [ ] 1.1 Completar las tablas de los `type` (decisiones 8 y 9):
  - En `messages.properties`, añadir `problem.not-found.*`, `problem.method-not-allowed.*` y
    `problem.not-acceptable.*` con los textos españoles de la decisión 8, y actualizar el comentario de cabecera.
  - Crear `messages_en.properties` (UTF-8) con las 44 claves `problem.<slug>.*` de los 22 `type` y los textos
    ingleses de la decisión 8.
  - Añadir `spring.messages.encoding=UTF-8` y `spring.messages.always-use-message-format=false` a
    `application.properties`; `fallback-to-system-locale=false` se queda.
  - En `ProblemTexts`, añadir los 3 `type` nuevos a la tabla española y una tabla inglesa con los 22.
  - Ampliar `ProblemMessagesTest`: `hasSize(19)` pasa a `hasSize(22)`; las dos tablas tienen las mismas claves
    (2 × 22 en este punto), ningún valor en blanco y cada `title`/`detail` es igual al de `ProblemTexts` en su idioma.
  - Tests con el `MessageSource` de la aplicación: `ApplicationContextRunner` con `MessageSourceAutoConfiguration` y
    las propiedades de `application.properties`, con `Locale.setDefault(Locale.ENGLISH)` restaurado en `finally`.
  - Escenarios: `document-api` / «Tablas de mensajes es y en» / «Configuración del MessageSource» y «El español no
    depende del idioma del sistema».

## 2. Idioma de la petición

- [ ] 2.1 Crear `ApiLocaleResolver` en `document.api` y registrarlo como bean `localeResolver` en una clase que
  implementa `WebMvcConfigurer` (decisión 5).
  - Algoritmo de la decisión 5 con `Locale.LanguageRange.parse` y `Locale.lookup` sobre `[es, en]`; `setLocale`
    lanza `UnsupportedOperationException`.
  - `ApiLocaleResolverTest` sin Spring, con `MockHttpServletRequest` y `Locale.setDefault(Locale.ENGLISH)`
    restaurado en `finally`, para toda la tabla de la decisión 5.
  - Escenarios: `document-api` / «Idioma de la respuesta» / «Variantes de los idiomas admitidos», «Lista con pesos»,
    «Idioma no admitido o cabecera ausente» y «Cabecera mal formada».
- [ ] 2.2 Resolver los Problem Details en el idioma de la petición (decisiones 1 y 5):
  - Crear `ApiMessages` (final, sin anotaciones de Spring) con `problemTitle` y `problemDetail`, resueltos sin
    argumentos.
  - `DocumentApiExceptionHandler` crea su `ApiMessages` en el constructor, lee el idioma con
    `LocaleContextHolder.getLocale()` y deja de usar la constante `LOCALE` fija, que se elimina.
  - Comprobar que `@WebMvcTest` carga el bean `localeResolver`: la primera aserción en inglés de esta tarea falla si
    no lo hace.
  - Tests con MockMvc en `DocumentControllerTest` y `DocumentControllerTooLargeTest`; los tests actuales en español
    pasan sin cambios.
  - Escenarios:
    - `document-api` / «Idioma de la respuesta» / «Sin cabecera, los textos siguen en español» y «Cabecera mal
      formada en la API».
    - `document-api` / «Problem Details en inglés» / «Errores de la petición en inglés», «Fichero demasiado grande en
      inglés», «PDF ilegible en inglés», «Fallos del LLM en inglés» y «Error interno en inglés».
    - `document-api` / «Contenido que no se traduce» / «Extensiones de los errores sin traducir».
    - `document-api` / «Registro en un único idioma» / «Error interno pedido en inglés».
    - `document-api` / «Error interno genérico» / «Excepción inesperada en el pipeline» (test actual, sin cambios).
    - `document-api` / «Errores como Problem Details» / «Falta la parte file», «Multipart mal formado en el servidor
      real» y «Petición que no es multipart» (tests actuales, sin cambios).
- [ ] 2.3 Crear `ContentLanguageFilter` (`OncePerRequestFilter`) en `document.api` (decisión 6).
  - Resuelve el idioma con el bean `ApiLocaleResolver`, fija `Content-Language` y añade `Vary: Accept-Language`
    antes de pasar la petición a la cadena.
  - Tests con MockMvc y tests nuevos con Tomcat real y el `HttpClient` del JDK: en `RealServerMultipartTest`
    (multipart mal formado) y en el test de servidor real con `max-file-size=1KB` (413).
  - Escenarios:
    - `document-api` / «Cabeceras de idioma» / «Respuesta 200 en inglés» y «Error sin cabecera».
    - `document-api` / «Idioma de la respuesta» / «Idioma en el servidor real».
    - `document-api` / «Problem Details en inglés» / «Un byte por encima del límite en el servidor real en inglés».

## 3. Problem Details para 404, 405 y 406

- [ ] 3.1 Cubrir 404, 405 y 406 (decisión 7):
  - En el advice, sobrescribir `handleNoResourceFoundException` y `handleNoHandlerFoundException` (`not-found`),
    `handleHttpRequestMethodNotSupported` (`method-not-allowed`, conservando `Allow`) y
    `handleHttpMediaTypeNotAcceptable` (`not-acceptable`).
  - Que todos los handlers, también los heredados que ya se sobrescriben (falta la parte, tipo de contenido, tamaño),
    respondan con `respond()`, que fija `Content-Type` `application/problem+json`.
  - Test unitario de `handleNoHandlerFoundException` (no se puede provocar por HTTP con el manejador de recursos
    estáticos activo): 404 `not-found`.
  - Volver a ejecutar los tests de «Falta la parte file» y «Rechazo TOO_LARGE del procesado» con la aserción de
    `Content-Type` `application/problem+json`.
  - Añadir `produces = MediaType.APPLICATION_JSON_VALUE` al `@PostMapping` de `DocumentController`.
  - Tests con MockMvc en los dos idiomas; el de 406 comprueba que el clasificador y el extractor falsos registran 0
    invocaciones.
  - Escenarios:
    - `document-api` / «Errores como Problem Details» / «Ruta inexistente», «Método no permitido», «Formato de
      respuesta no admitido sin llamar al LLM» y «Ningún error sale con el formato por defecto de Spring».
    - `document-api` / «Problem Details en inglés» / «404, 405 y 406 en inglés».
    - `document-api` / «Cabeceras de idioma» / «Idioma no admitido».
    - `document-api` / «Errores como Problem Details» / «Falta la parte file» y `document-api` / «Fichero demasiado
      grande» / «Rechazo TOO_LARGE del procesado» (tests actuales, con la aserción de `Content-Type`).

## 4. Avisos del procesado con argumentos (`processing`)

- [ ] 4.1 Añadir los argumentos a los avisos (decisiones 2 y 3):
  - `WarningCode.argumentCount()` con los valores de la decisión 3.
  - `ProcessingWarning(code, page, message, args)`: rechaza `args` nulo, con elementos nulos, de otro tamaño o, en
    los avisos con página, con `args[0]` distinto de la página en decimal; guarda una copia inmutable. `message` se
    conserva sin cambios.
  - `PdfTextExtractor` pasa `[página]`, `[página, maxImagePixels, MIN_OCR_DPI]` o `[]`, nunca el detalle del OCR ni
    de la excepción.
  - Actualizar las construcciones de `ProcessingWarning` en los tests y añadir los nuevos en `OcrProcessingTest` y
    `ProcessingModelTest`. Los tests actuales que leen `message` (por ejemplo `"tesseract no encontrado"`) siguen
    igual.
  - La API sigue devolviendo `ProcessingWarning.message` hasta la tarea 6.
  - Escenarios: `pdf-text-extraction` / «Argumentos de los avisos» / todos.
- [ ] 4.2 Registrar cada aviso en `PdfTextExtractor` (decisión 2): una sola línea WARN en español con código, página
  (si la hay) y detalle (si lo hay): `OcrResult.detail()` recortado a 500 caracteres y con los saltos de línea
  cambiados por espacios, o solo el nombre simple de la clase de la excepción que captura `PdfTextExtractor`. Sin
  texto de páginas, nombre de fichero, mensajes de esas excepciones ni trazas.
  - Tests con `OutputCaptureExtension` en `OcrProcessingTest`.
  - Escenarios: `pdf-text-extraction` / «Registro del detalle de los avisos» / todos.

## 5. Hallazgos con argumentos y sus mensajes en la API

- [ ] 5.1 Sustituir `Finding.message` por `args` y generar el mensaje en la API (decisiones 1, 2, 3 y 4). Va en una
  sola tarea porque al quitar `message` la API deja de compilar si no se adapta a la vez.
  - `FindingCode.argumentCount()` con los valores de la decisión 3.
  - `Finding(code, severity, path, args)` y `Finding.of(code, path, String... args)`: rechaza `args` nulo, con
    elementos nulos o de otro tamaño, y guarda una copia inmutable.
  - Las reglas de `validation.internal` pasan los argumentos de la tabla de la decisión 3 (`toPlainString()`,
    `LocalDate.toString()`, texto tal cual) y dejan de construir texto.
  - Actualizar los tests existentes enumerados en la cabecera: `PipelineResultTest:42`, `InvoiceValidatorTest`
    (helper `finding()` de la línea 56, `IgnoringFields("message")` → `"args"` en las líneas 61, 76 y 428, y
    `message()` → `args()` en las líneas 189, 524 y 541, esta con `["\"basura\""]`), `ValidationReportTest` y
    `FormatIssueRuleTest`.
  - Añadir las 11 claves `finding.<CODE>` a `messages.properties` y `messages_en.properties` con las plantillas de la
    decisión 3, sin el carácter `'`.
  - `ApiMessages.finding(Finding, Locale)` resuelve `finding.<CODE>` con `args`.
  - `DocumentResponseMapper.toResponse(completed, messages, locale)` genera el `message` de cada hallazgo; el
    controlador crea su `ApiMessages` y pasa `LocaleContextHolder.getLocale()`.
  - `ProblemMessagesTest` sigue exigiendo las mismas claves en las dos tablas (2 × 22 + 11 en este punto).
  - Escenarios:
    - `field-validation` / «Hallazgos de validación», «Campos obligatorios de la factura», «Incidencias de formato
      como hallazgos» y «Argumentos de los hallazgos» / todos.
    - `document-api` / «Mensajes de hallazgos y avisos en el idioma de la respuesta» / «Hallazgo con argumentos en
      los dos idiomas», «Argumento con comillas simples y llaves» y «Hallazgo sin argumentos».
    - `document-api` / «Tablas de mensajes es y en» / «Caracteres no ASCII».

## 6. Mensajes de los avisos en la API

- [ ] 6.1 Generar el `message` de los avisos en la API (decisiones 2, 3 y 4):
  - Añadir las 6 claves `warning.<CODE>` a las dos tablas con las plantillas de la decisión 3, sin el carácter `'`.
  - `ApiMessages.warning(ProcessingWarning, Locale)` resuelve `warning.<CODE>` con `args`, y
    `DocumentResponseMapper` lo usa en lugar de `ProcessingWarning.message`.
  - Test unitario de `ApiMessages` con el `MessageSource` de la aplicación (`ApplicationContextRunner` con
    `MessageSourceAutoConfiguration` y las propiedades de `application.properties`) para los números largos.
  - Completar `ProblemMessagesTest`: las dos tablas con las mismas 2 × 22 + `FindingCode.values().length` + `WarningCode.values().length` (61 hoy) claves, una clave por cada `type` y por cada valor
    de `FindingCode` y `WarningCode`, y plantillas formateadas con argumentos de muestra según `argumentCount()`.
  - Escenarios:
    - `document-api` / «Mensajes de hallazgos y avisos en el idioma de la respuesta» / «Aviso con página sin el
      detalle del OCR», «Detalle del OCR solo en el log» (con `OutputCaptureExtension`; usa el log de la 4.2) y
      «Números sin separadores ni redondeo».
    - `document-api` / «Tablas de mensajes es y en» / «Mismas claves y ningún texto en blanco», «Una clave por cada
      type y por cada código» y «Plantillas que conservan sus argumentos».

## 7. Contenido que no se traduce, logs y arquitectura

- [ ] 7.1 Documentar en el Javadoc de `DocumentResponse.Classification` que `reason` es texto generado por el modelo,
  devuelto tal cual y sin traducir, y en el de `DocumentResponse.Finding` y `DocumentResponse.Warning` que `message`
  sale en el idioma de la respuesta (decisión 11).
  - Tests con MockMvc que comparan las respuestas en los dos idiomas.
  - Escenarios:
    - `document-api` / «Contenido que no se traduce» / «Mismo cuerpo salvo los mensajes» y «Motivo de un documento
      no soportado».
    - `document-api` / «Registro en un único idioma» / «Documento procesado pedido en inglés».
- [ ] 7.2 Añadir a `ArchitectureTest` la regla de la decisión 1.
  - Escenario: `document-api` / «Traducción solo en la API» / «Regla de arquitectura de la traducción».

## 8. Cierre

- [ ] 8.1 Ejecutar `env -u ANTHROPIC_API_KEY ./mvnw -o verify` desde `backend/` y comprobar:
  - Que termina en verde.
  - Que cada escenario de los deltas tiene al menos un test con su comentario `// Spec:`.
  - Que `git diff main -- backend/src/test/java/com/docintel/document/api` no cambia ninguna aserción de texto
    español existente.
- [ ] 8.2 Anotar en `docs/bitacora.md` las decisiones del cambio: idioma por `Accept-Language`, argumentos canónicos,
  `Finding` sin mensaje, aviso sin detalle técnico en la API pero con él en el log, 404/405/406 y `reason` sin traducir.
- [ ] 8.3 Ejecutar `openspec validate add-api-i18n --strict` y comprobar que pasa.
