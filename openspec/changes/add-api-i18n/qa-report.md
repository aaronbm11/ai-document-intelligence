# Informe de QA: add-api-i18n

- Fecha: 2026-12-01
- Rama: `change/add-api-i18n` (código sin commitear)
- Evaluación con LLM: no aplica (el cambio no toca prompts, modelos ni llamadas). No se ha hecho ninguna llamada real al LLM ni se ha leído `.env`.

## Veredicto

**LISTO.** Build y tests verdes en los dos perfiles, 70/70 escenarios con test, 14/14 tareas marcadas, `openspec validate --strict` pasa, la prueba real del jar cumple las tablas y no aparecen secretos, texto de documentos ni trazas.

## 1. Build y tests (desde `backend/`)

| Comando | Resultado | Tests | Fallos | Errores | Omitidos |
|---------|-----------|-------|--------|---------|----------|
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify` | BUILD SUCCESS (exit 0, 27,6 s) | 744 | 0 | 0 | 0 |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B clean verify -Pocr` | BUILD SUCCESS (exit 0) | 745 | 0 | 0 | 0 |

- La diferencia de 1 test es `com.docintel.processing.ocr.TesseractRealOcrTest` (grupo `ocr`), que solo corre con `-Pocr`. Coincide con lo que afirma el implementer (744/745).
- Tests `llm`: los únicos con `@Tag("llm")` son `ClaudeLiveSmokeTest` y `ClaudeClassifierLiveSmokeTest`; el `pom.xml` excluye `llm` en los dos perfiles y no hay informe suyo en `target/surefire-reports` (78 XML). El único fichero que contiene «llm» en el nombre es `EndToEndWithoutLlmTest`, que usa el servidor falso.
- Las líneas `ERROR`/`WARN` del log del build son las esperadas de los tests (excepción provocada a propósito para el 500 genérico, validación de `ClaudeProperties`, errores HTTP simulados del SDK). No hay ninguna línea de traza (`at ...`) ni `Caused by`.

## 2. Matriz de trazabilidad

Los 70 `#### Scenario` de los tres deltas (document-api 43, field-validation 15, pdf-text-extraction 12) tienen al menos un test con el comentario exacto `// Spec: <capacidad> / Requirement: <requisito> / Scenario: <escenario>`. Todas las clases citadas están en surefire con 0 fallos. Escenarios sin test: **ninguno**.

| # | Capacidad | Requisito | Escenario | Test(s) | Estado |
|---|-----------|-----------|-----------|---------|--------|
| 1 | document-api | Errores como Problem Details | Falta la parte file | DocumentControllerTest | Pasa |
| 2 | document-api | Errores como Problem Details | Multipart mal formado en el servidor real | RealServerMultipartTest | Pasa |
| 3 | document-api | Errores como Problem Details | Petición que no es multipart | DocumentControllerTest | Pasa |
| 4 | document-api | Errores como Problem Details | Ruta inexistente | DocumentControllerTest | Pasa |
| 5 | document-api | Errores como Problem Details | Método no permitido | DocumentControllerTest | Pasa |
| 6 | document-api | Errores como Problem Details | Formato de respuesta no admitido sin llamar al LLM | DocumentControllerTest | Pasa |
| 7 | document-api | Errores como Problem Details | Ningún error sale con el formato por defecto de Spring | DocumentControllerTest | Pasa |
| 8 | document-api | Error interno genérico | Excepción inesperada en el pipeline | DocumentControllerTest | Pasa |
| 9 | document-api | Idioma de la respuesta | Variantes de los idiomas admitidos | ApiLocaleResolverTest | Pasa |
| 10 | document-api | Idioma de la respuesta | Lista con pesos | ApiLocaleResolverTest | Pasa |
| 11 | document-api | Idioma de la respuesta | Idioma no admitido o cabecera ausente | ApiLocaleResolverTest | Pasa |
| 12 | document-api | Idioma de la respuesta | Cabecera mal formada | ApiLocaleResolverTest, DocumentControllerTest | Pasa |
| 13 | document-api | Idioma de la respuesta | Sin cabecera, los textos siguen en español | DocumentControllerTest | Pasa |
| 14 | document-api | Idioma de la respuesta | Cabecera mal formada en la API | DocumentControllerTest | Pasa |
| 15 | document-api | Idioma de la respuesta | Idioma en el servidor real | RealServerMultipartTest | Pasa |
| 16 | document-api | Cabeceras de idioma | Respuesta 200 en inglés | DocumentControllerTest | Pasa |
| 17 | document-api | Cabeceras de idioma | Error sin cabecera | DocumentControllerTest | Pasa |
| 18 | document-api | Cabeceras de idioma | Idioma no admitido | DocumentControllerTest | Pasa |
| 19 | document-api | Tablas de mensajes es y en | Mismas claves y ningún texto en blanco | ProblemMessagesTest | Pasa |
| 20 | document-api | Tablas de mensajes es y en | Una clave por cada type y por cada código | ProblemMessagesTest | Pasa |
| 21 | document-api | Tablas de mensajes es y en | Plantillas que conservan sus argumentos | ProblemMessagesTest | Pasa |
| 22 | document-api | Tablas de mensajes es y en | Caracteres no ASCII | ProblemMessagesTest | Pasa |
| 23 | document-api | Tablas de mensajes es y en | Configuración del MessageSource | ProblemMessagesTest | Pasa |
| 24 | document-api | Tablas de mensajes es y en | El español no depende del idioma del sistema | ProblemMessagesTest | Pasa |
| 25 | document-api | Problem Details en inglés | Errores de la petición en inglés | DocumentControllerTest | Pasa |
| 26 | document-api | Problem Details en inglés | Fichero demasiado grande en inglés | DocumentControllerTooLargeTest | Pasa |
| 27 | document-api | Problem Details en inglés | Un byte por encima del límite en el servidor real en inglés | RealServerMultipartTest | Pasa |
| 28 | document-api | Problem Details en inglés | PDF ilegible en inglés | DocumentControllerTest | Pasa |
| 29 | document-api | Problem Details en inglés | Fallos del LLM en inglés | DocumentControllerTest | Pasa |
| 30 | document-api | Problem Details en inglés | Error interno en inglés | DocumentControllerTest | Pasa |
| 31 | document-api | Problem Details en inglés | 404, 405 y 406 en inglés | DocumentControllerTest | Pasa |
| 32 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Hallazgo con argumentos en los dos idiomas | DocumentControllerTest | Pasa |
| 33 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Aviso con página sin el detalle del OCR | DocumentControllerTest | Pasa |
| 34 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Detalle del OCR solo en el log | DocumentControllerTest | Pasa |
| 35 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Argumento con comillas simples y llaves | DocumentControllerTest | Pasa |
| 36 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Números sin separadores ni redondeo | ApiMessagesTest | Pasa |
| 37 | document-api | Mensajes de hallazgos y avisos en el idioma de la respuesta | Hallazgo sin argumentos | DocumentControllerTest | Pasa |
| 38 | document-api | Contenido que no se traduce | Mismo cuerpo salvo los mensajes | DocumentControllerTest | Pasa |
| 39 | document-api | Contenido que no se traduce | Motivo de un documento no soportado | DocumentControllerTest | Pasa |
| 40 | document-api | Contenido que no se traduce | Extensiones de los errores sin traducir | DocumentControllerTest | Pasa |
| 41 | document-api | Registro en un único idioma | Error interno pedido en inglés | DocumentControllerTest | Pasa |
| 42 | document-api | Registro en un único idioma | Documento procesado pedido en inglés | DocumentControllerTest | Pasa |
| 43 | document-api | Traducción solo en la API | Regla de arquitectura de la traducción | ArchitectureTest | Pasa |
| 44 | field-validation | Hallazgos de validación | Varios errores a la vez | FindingArgumentsTest, InvoiceValidatorTest | Pasa |
| 45 | field-validation | Hallazgos de validación | El hallazgo no tiene mensaje | FindingArgumentsTest | Pasa |
| 46 | field-validation | Campos obligatorios de la factura | Falta el NIF del emisor | InvoiceValidatorTest | Pasa |
| 47 | field-validation | Campos obligatorios de la factura | Falta el total | InvoiceValidatorTest | Pasa |
| 48 | field-validation | Campos obligatorios de la factura | Opcionales ausentes no generan hallazgos | InvoiceValidatorTest | Pasa |
| 49 | field-validation | Campos obligatorios de la factura | Número de factura en blanco en la salida bruta | InvoiceValidatorTest | Pasa |
| 50 | field-validation | Campos obligatorios de la factura | NIF del emisor en blanco en la salida bruta | InvoiceValidatorTest | Pasa |
| 51 | field-validation | Campos obligatorios de la factura | NIF del emisor reducido al prefijo de país | InvoiceValidatorTest | Pasa |
| 52 | field-validation | Campos obligatorios de la factura | Opcionales en blanco en la salida bruta | InvoiceValidatorTest | Pasa |
| 53 | field-validation | Incidencias de formato como hallazgos | Fecha de emisión inexistente | InvoiceValidatorTest | Pasa |
| 54 | field-validation | Incidencias de formato como hallazgos | Texto original con caracteres especiales | FindingArgumentsTest | Pasa |
| 55 | field-validation | Argumentos de los hallazgos | Número de argumentos por código | FindingArgumentsTest | Pasa |
| 56 | field-validation | Argumentos de los hallazgos | Argumentos de cada regla | FindingArgumentsTest | Pasa |
| 57 | field-validation | Argumentos de los hallazgos | Lista de argumentos no válida | FindingArgumentsTest | Pasa |
| 58 | field-validation | Argumentos de los hallazgos | Copia inmutable de los argumentos | FindingArgumentsTest | Pasa |
| 59 | pdf-text-extraction | Argumentos de los avisos | Aviso de OCR con su página | OcrProcessingTest | Pasa |
| 60 | pdf-text-extraction | Argumentos de los avisos | Fallo del OCR por excepción | OcrProcessingTest | Pasa |
| 61 | pdf-text-extraction | Argumentos de los avisos | Página demasiado grande con sus límites | OcrProcessingTest | Pasa |
| 62 | pdf-text-extraction | Argumentos de los avisos | Documento sin texto | OcrProcessingTest | Pasa |
| 63 | pdf-text-extraction | Argumentos de los avisos | Número de argumentos por código | ProcessingModelTest | Pasa |
| 64 | pdf-text-extraction | Argumentos de los avisos | Argumentos no válidos | ProcessingModelTest | Pasa |
| 65 | pdf-text-extraction | Argumentos de los avisos | Copia inmutable de los argumentos | ProcessingModelTest | Pasa |
| 66 | pdf-text-extraction | Registro del detalle de los avisos | Detalle del OCR en el log | OcrProcessingTest | Pasa |
| 67 | pdf-text-extraction | Registro del detalle de los avisos | Detalle largo recortado | OcrProcessingTest | Pasa |
| 68 | pdf-text-extraction | Registro del detalle de los avisos | Excepción del OCR sin su mensaje | OcrProcessingTest | Pasa |
| 69 | pdf-text-extraction | Registro del detalle de los avisos | Avisos sin página ni detalle | OcrProcessingTest | Pasa |
| 70 | pdf-text-extraction | Registro del detalle de los avisos | Detalle de varias líneas en una sola línea | OcrProcessingTest | Pasa |

## 3. Tareas y validación

- `tasks.md`: 14/14 tareas marcadas `[x]` (1.1, 2.1, 2.2, 2.3, 3.1, 4.1, 4.2, 5.1, 6.1, 7.1, 7.2, 8.1, 8.2, 8.3).
- `bash -ilc 'openspec validate add-api-i18n --strict'` → `Change 'add-api-i18n' is valid`.

## 4. Prueba real del jar (sin `ANTHROPIC_API_KEY`, `127.0.0.1:18093`)

Arranca en 2,2 s; avisa de que falta `ANTHROPIC_API_KEY` (NOT_CONFIGURED) sin mostrar ningún valor.

| # | Petición | Estado | Content-Language | Vary | Content-Type | title / detail | ¿Coincide con la tabla? |
|---|----------|--------|------------------|------|--------------|----------------|-------------------------|
| 1 | POST no PDF, `Accept-Language: en` | 422 | en | Accept-Language | application/problem+json | The file is not a PDF / The file does not start with the %PDF- signature of a PDF document. | Sí (`code` NOT_A_PDF) |
| 2 | POST no PDF, sin cabecera | 422 | es | Accept-Language | application/problem+json | El fichero no es un PDF / El fichero no empieza por la firma %PDF- de un documento PDF. | Sí |
| 3 | POST no PDF, `Accept-Language: fr` | 422 | es | Accept-Language | application/problem+json | Igual que la fila 2 | Sí |
| 4 | POST no PDF, `Accept-Language: en;q=abc` | 422 | es | Accept-Language | application/problem+json | Igual que la fila 2 | Sí |
| 5 | GET /api/documents | 405 | es | Accept-Language | application/problem+json | Método no permitido / El método HTTP no está permitido en esta ruta. | Sí (`Allow: POST`) |
| 5b | GET /api/documents, `en` | 405 | en | Accept-Language | application/problem+json | Method not allowed / The HTTP method is not allowed on this path. | Sí (`Allow: POST`) |
| 6 | POST /api/otra | 404 | es | Accept-Language | application/problem+json | Recurso no encontrado / La ruta solicitada no existe. | Sí |
| 6b | POST /api/otra, `en` | 404 | en | Accept-Language | application/problem+json | Resource not found / The requested path does not exist. | Sí |
| 7 | POST con `Accept: text/plain` | 406 | es | Accept-Language | application/problem+json | Formato de respuesta no admitido / La API solo puede responder con application/json. | Sí |
| 7b | POST con `Accept: text/plain`, `en` | 406 | en | Accept-Language | application/problem+json | Response format not acceptable / The API can only respond with application/json. | Sí |
| 8 | POST de 11 534 345 bytes (más de 10 MiB), `en` | 413 | en | Accept-Language | application/problem+json | File too large / The file exceeds the maximum allowed size. | Sí (`code` TOO_LARGE, `Connection: close`) |

- `type`, `status`, `instance` y `code` son iguales en los dos idiomas.
- Proceso detenido con SIGTERM (cierre ordenado: «Graceful shutdown complete»); después no queda ningún proceso del jar, `ss -ltn` no muestra `:18093` y `curl` a ese puerto da código 000 (exit 7, conexión rechazada).
- Observación (no bloquea): la respuesta 406 incluye además la cabecera `Accept: application/json`, que Spring añade por defecto. La spec no la exige ni la prohíbe.

## 5. Paridad de las tablas

- `messages.properties`: 61 claves (61 únicas). `messages_en.properties`: 61 claves (61 únicas). `diff` de las claves ordenadas: idénticas.
- Sin líneas de continuación (`\` al final). Los 22 textos `problem.*` en inglés coinciden exactamente con la tabla de la decisión 8 de `design.md`. Los 3 textos nuevos en español también; los 19 anteriores no cambian (`git diff` solo añade las 6 líneas de `not-found`, `method-not-allowed` y `not-acceptable`).

## 6. Seguridad

| Salida | `sk-ant-` | Trazas (`at ...` / `Caused by`) | Texto del fichero subido |
|--------|-----------|----------------------------------|--------------------------|
| Build sin perfil | 0 | 0 | — |
| Build `-Pocr` | 0 | 0 | — |
| Respuestas de curl | 0 | 0 | 0 |
| Log del jar | 0 | 0 | 0 (solo `Documento rechazado: código=NOT_A_PDF`) |
