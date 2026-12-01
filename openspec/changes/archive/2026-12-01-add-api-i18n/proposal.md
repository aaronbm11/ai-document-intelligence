# Propuesta: add-api-i18n

## Why

La API solo habla español. El cambio `add-document-pipeline-api` dejó preparada la internacionalización (claves
`problem.<slug>.*` en `messages.properties`, `MessageSource` y `spring.messages.fallback-to-system-locale=false`),
pero resuelve siempre con un `Locale` español fijo y no mira `Accept-Language`. Además:

- Los mensajes de los hallazgos de validación (`Finding.message`) y de los avisos del procesado
  (`ProcessingWarning.message`) se construyen en Java, en español, dentro de los módulos de dominio. Traducirlos
  así obligaría a meter idiomas en `validation` y `processing`.
- 404, 405 y 406 salen con el formato por defecto de Spring, en inglés y sin `type` propio. Quedó pendiente en el
  cambio anterior.
- Los avisos del OCR devuelven en la respuesta 200 texto técnico que no es nuestro (la salida de error de Tesseract
  o el nombre y el mensaje de una excepción), algo que los Problem Details ya prohíben.

El frontend tendrá su propio cambio de traducciones y necesita una API que responda en el idioma del usuario.

## What Changes

- **Idioma de la respuesta según `Accept-Language`.** Idiomas admitidos: `es` (por defecto) y `en`. Un
  `LocaleResolver` propio de la API interpreta la cabecera con pesos (RFC 9110 / RFC 4647), ignora la región
  (`en-US` → `en`) y cae en `es` si la cabecera falta, está mal formada o no pide ningún idioma admitido. Nunca usa
  el idioma del sistema.
- **Cabeceras de idioma en todas las respuestas de la API:** `Content-Language: es|en` y `Vary: Accept-Language`.
- **Se traduce todo lo que es nuestro:**
  - `title` y `detail` de los Problem Details, con `messages.properties` (es) y el nuevo `messages_en.properties`
    (en), con exactamente las mismas claves.
  - El `message` de cada hallazgo y de cada aviso de la respuesta 200. La API lo genera en el idioma pedido con la
    clave `finding.<CODE>` / `warning.<CODE>` y los argumentos del hallazgo o del aviso.
- **El dominio deja de producir texto para la API:**
  - `Finding` (validation) cambia `message` por `args`: la lista ordenada de los datos del mensaje como cadenas
    canónicas (importes con `toPlainString()`, fechas ISO 8601, texto del documento tal cual). Cada `FindingCode`
    declara cuántos argumentos lleva.
  - `ProcessingWarning` (processing) añade `args` (la página y, si aplica, los límites) y **conserva** `message` como
    texto de diagnóstico en español, que la API ya no devuelve. Cada `WarningCode` declara cuántos argumentos lleva.
  - El detalle técnico del OCR deja de salir en la respuesta 200, pero `PdfTextExtractor` lo registra en el log
    (WARN, en español): código, página y extracto de la salida de error recortado a 500 caracteres o, si hubo una
    excepción, solo el nombre de su clase. Sin texto del documento, nombre de fichero ni secretos.
  - Los argumentos se insertan tal cual en los dos idiomas (`181.50`, `2026-11-27`), sin formato numérico ni de
    fecha por idioma.
- **Problem Details propios es/en para 404 (`not-found`), 405 (`method-not-allowed`) y 406 (`not-acceptable`).**
  El endpoint declara `produces = application/json`, de modo que un 406 se decide antes de llamar al pipeline y no
  cuesta dinero.
- **Lo que no se traduce:** los códigos (`NOT_A_PDF`, `TOTAL_INCOHERENTE`…), los `type` URN, los nombres de campos y
  rutas, los valores extraídos, las citas, los `rawValue` y el `reason` de la clasificación, que es texto generado por
  el modelo y se devuelve tal cual. Los prompts no cambian.
- **Logs siempre en español**, sea cual sea `Accept-Language`.
- **Tests:** una prueba de paridad de las dos tablas de mensajes (mismas claves, sin textos en blanco, una clave por
  cada código y plantillas que conservan sus argumentos), escenarios en inglés para una muestra representativa de
  errores y mensajes, y una regla de arquitectura que deja `MessageSource`, `LocaleResolver`, `MessageFormat` y
  `ResourceBundle` solo en `document.api`. Los tests actuales con textos exactos en español siguen pasando sin
  cambios porque `es` es el idioma por defecto. Ningún test llama al LLM real.

## Capacidades afectadas

- `document-api`:
  - `MODIFIED` «Errores como Problem Details»: cubre también 404, 405 y 406, y los textos son los del idioma de la
    respuesta.
  - `MODIFIED` «Error interno genérico»: el `detail` es el de `problem.internal-error.detail` en el idioma de la
    respuesta.
  - `ADDED`: «Idioma de la respuesta», «Cabeceras de idioma», «Tablas de mensajes es y en», «Problem Details en
    inglés», «Mensajes de hallazgos y avisos en el idioma de la respuesta», «Contenido que no se traduce», «Registro
    en un único idioma» y «Traducción solo en la API».
- `field-validation`:
  - `MODIFIED` «Hallazgos de validación» (argumentos en lugar de mensaje), «Campos obligatorios de la factura» y
    «Incidencias de formato como hallazgos» (sus escenarios hablaban del mensaje).
  - `ADDED` «Argumentos de los hallazgos».
- `pdf-text-extraction`: `ADDED` «Argumentos de los avisos» y «Registro del detalle de los avisos». Los requisitos
  actuales no cambian: el aviso conserva su `message`.
- `document-pipeline`, `extraction-schema`, `document-classification`, `claude-extraction` y
  `claude-classification` no cambian.

## Decisiones del usuario recogidas

1. Se traduce todo lo que es nuestro: Problem Details y mensajes de hallazgos y avisos de la respuesta 200.
2. Problem Details propios es/en para 404, 405 y 406.
3. El `reason` de la clasificación no se traduce y los prompts no cambian.

## Decisiones confirmadas por el usuario

1. **El detalle técnico del OCR sale de la respuesta 200 y queda en el log.** La API genera el mensaje del aviso solo
   con código y argumentos. `PdfTextExtractor` registra cada aviso en español con el detalle del OCR recortado a 500
   caracteres, o solo el nombre de la clase de la excepción, sin texto del documento, sin nombre de fichero y sin
   secretos (decisión 2 del diseño).
2. **Argumentos canónicos**, iguales a los del JSON en los dos idiomas (`180.00`, `2026-11-27`). El formato local de
   importes y fechas queda para el frontend (decisión 3).
3. **Se elimina `Finding.message`** y se sustituye por `args`. Se aceptan los dos ajustes de texto en español:
   `SIN_RESPALDO` sin cita ni página y una sola plantilla para `SUMA_LINEAS_INCOHERENTE` (decisiones 2 y 3).

## Qué queda fuera

- El frontend y sus traducciones (cambio propio).
- Idiomas distintos de `es` y `en`.
- Traducir contenido generado por el LLM (`reason`) o los valores, citas y textos del documento.
- Elegir el idioma por parámetro de consulta, cookie o perfil de usuario: solo cuenta `Accept-Language`.
- Traducir los logs, los mensajes de las excepciones o los textos de diagnóstico del dominio
  (`ProcessingWarning.message`, `Rejected.message`, `ExtractionFailedException`).
- Formatear importes o fechas según el idioma.
- Problem Details propios para otras excepciones de Spring MVC que el único endpoint actual no puede provocar
  (parámetros, cuerpo JSON, variables de ruta, peticiones asíncronas).
- Persistencia, Docker Compose y autenticación.
