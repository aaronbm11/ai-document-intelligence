# Propuesta: add-document-pipeline-api

## Why

Todas las piezas del flujo existen por separado, pero nada las une ni hay forma de usarlas desde fuera:

- `processing` obtiene el texto por página de un PDF.
- `extraction` define la clasificación (`ClassificationResult`, `RoutingDecision`), el enrutado
  (`ExtractionService`) y un extractor real con Claude.
- `validation` decide `VALID` / `NEEDS_REVIEW`.

Además, **nadie produce hoy una `ClassificationResult`**: solo existe el modelo. Sin un clasificador real, sin una
orquestación y sin una API, la aplicación no puede procesar un PDF de principio a fin. El frontend, la revisión humana
y la evaluación dependen de ese flujo.

Este cambio añade las tres piezas que faltan: un clasificador con Claude, el servicio que orquesta el flujo completo y
una API REST síncrona que recibe un PDF y devuelve el resultado en JSON. Respeta las reglas del proyecto: los tests
nunca llaman al LLM real, los secretos y el texto del documento no salen en logs ni respuestas y cada llamada
registra sus metadatos y su coste.

## What Changes

- **Puerto `DocumentClassifier`** en `com.docintel.extraction`, junto a `ClassificationResult`. Recibe el texto por
  página y devuelve un `ClassifierOutput`: la clasificación y los metadatos opcionales de la llamada. Si falla, lanza
  la `ExtractionFailedException` que ya existe, con el mismo catálogo de motivos.
- **Adaptador `ClaudeDocumentClassifier`** en `com.docintel.extraction.adapter.claude`. Reutiliza el cliente del SDK,
  `ClaudeProperties` (clave, URL base, tiempo máximo, reintentos y precios), la traducción de errores, el enmascarado
  de la clave, `CostEstimator`, la delimitación `<document>/<page>` y los metadatos del extractor.
  - Salida estructurada con un esquema pequeño (`schemas/classification.schema.json`): `candidates` (lista de tipos)
    y `reason`. Es exactamente lo que pide la spec vigente de `document-classification`. Esa spec no tiene confianza
    ni umbrales: la ambigüedad se expresa con varios candidatos (ver la decisión 3 del diseño).
  - Prompt versionado en `prompts/classification/v1.md`.
  - Modelo, `max_tokens`, `effort` y versión de prompt propios, configurables en
    `docintel.extraction.claude.classification.*`. Por defecto usa `claude-haiku-5-5`, `max_tokens` 2048 y `effort`
    `low`. No envía `thinking`.
- **Pipeline `DocumentPipeline`** en el módulo `document`, sin dependencias de Spring. Encadena:
  1. PDF → `PdfTextExtractor`, con sus rechazos tipados y sus avisos.
  2. Si no hay texto en ninguna página (`NO_TEXT_IN_DOCUMENT`), termina **sin llamar al LLM**.
  3. Clasificación con un **extracto**: las 2 primeras páginas con texto, como mucho 4 000 caracteres por página.
     Ambos límites son configurables.
  4. `RoutingDecision`: `EXTRACT`, `UNSUPPORTED` o `NEEDS_REVIEW`.
  5. Extracción con el texto completo.
  6. Validación con el texto completo.

  Devuelve un resultado sellado:
  - `Rejected`: el PDF no se acepta.
  - `Failed`: falló el LLM. Indica la etapa, el motivo y si se puede reintentar.
  - `Completed`: el flujo terminó. Tiene un resultado (`EXTRACTED`, `UNSUPPORTED`, `AMBIGUOUS` o `NO_TEXT`) y un
    estado final (`VALID`, `NEEDS_REVIEW` o `UNSUPPORTED`).

  Acumula los metadatos de cada llamada al LLM (tokens, latencia y coste por llamada y en total) y los del procesado
  del PDF.
- **API REST síncrona** con Spring MVC: se añade el starter web vigente en Spring Boot 4.2, que se verifica en una
  tarea.
  - `POST /api/documents` (multipart, parte `file`) devuelve 200 con el resultado completo en JSON. Usa DTOs
    `record` separados del dominio y un mapeo explícito.
  - Los importes van como **cadenas decimales** sin perder precisión. Las fechas van en ISO 8601. Un campo ausente
    se devuelve siempre como `{ "value": null, "page": null, "quote": null }`.
- **Errores con Problem Details (RFC 9457)**, mediante `ProblemDetail` y un `@RestControllerAdvice`. Cada tipo de
  error tiene un `type` estable (`urn:docintel:problem:<slug>`).

  | Caso | Código |
  |------|--------|
  | Falta el fichero o el multipart está mal formado | 400 |
  | La petición no es `multipart/form-data` | 415 |
  | El fichero supera el límite (alineado con los 10 MiB de `processing`) | 413 |
  | `NOT_A_PDF`, `ENCRYPTED`, `UNREADABLE`, `NO_PAGES` o `TOO_MANY_PAGES` | 422 |
  | Fallo del LLM | 502, 503 o 504, según el motivo, con `Retry-After: 30` si se puede reintentar |
  | Error inesperado | 500 genérico, sin detalles internos |

  Un documento `UNSUPPORTED`, ambiguo o sin texto **no es un error**: responde 200 con su estado.
- **Protección de la demo local frente al coste:**
  - Sin clave, el clasificador falla con `NOT_CONFIGURED` sin tocar la red y la API responde 503.
  - Ningún PDF rechazado ni ningún documento sin texto llega al LLM.
  - La clasificación usa un extracto y Haiku.
  - El servidor escucha solo en `127.0.0.1` por defecto.
  - Cada petición registra en el log sus tokens y su coste.
- **Arquitectura (ArchUnit):**
  - Ningún módulo depende de `document`.
  - El núcleo de `document` no depende de Spring, de Jackson ni del SDK.
  - Solo `document.api` usa Spring Web y `jakarta.servlet`.
  - `document` no depende de los adaptadores de `extraction`.
- **Tests sin LLM real:**
  - El pipeline se prueba con PDF generados (`TestPdfs`), OCR falso y fakes del clasificador y del extractor.
  - La API se prueba con MockMvc, comparando el JSON exacto, los Problem Details y los códigos de estado.
  - Hay un test de extremo a extremo con `@SpringBootTest` y el servidor falso `FakeAnthropicApi`, con respuestas
    grabadas de clasificación y de extracción.
  - El adaptador de clasificación se prueba con el servidor falso, comprobando el cuerpo de cada petición.
  - Hay una prueba real opcional del clasificador (`@Tag("llm")`, perfil `llm`), que solo se ejecuta con
    confirmación del usuario.

## Capacidades afectadas

- `document-classification`: `ADDED` «Contrato del clasificador de documentos». Los requisitos actuales no cambian.
- `claude-classification` (nueva): adaptador de Claude para el clasificador.
- `document-pipeline` (nueva): orquestación del flujo completo y su resultado.
- `document-api` (nueva): endpoint REST, contrato JSON y Problem Details.
- `claude-extraction`: `MODIFIED` «Tests del adaptador sin LLM real», porque ahora hay dos pruebas reales con la
  etiqueta `llm`. El comportamiento del extractor no cambia. Se permite refactorizar por dentro el adaptador para
  compartir código con el clasificador, siempre que los tests actuales sigan pasando sin cambiar sus aserciones.
- `pdf-text-extraction`, `extraction-schema` y `field-validation` no cambian.

## Decisiones confirmadas por el usuario

1. Sin confianza numérica en la clasificación: la duda se expresa con varios candidatos, que llevan a
   `NEEDS_REVIEW`. Se podrá reconsiderar en un cambio propio cuando la evaluación permita calibrarla.
2. El clasificador usa `claude-haiku-5-5` por defecto (configurable).
3. Códigos de entrada: 415 si la petición no es multipart; 400 si el multipart está roto o le falta la parte `file`;
   422 para los rechazos del PDF.
4. `server.address=127.0.0.1` por defecto. En los 502/503/504 el `detail` es un texto fijo; el mensaje del proveedor
   solo va al log.
5. El formato Problem Details con textos propios es obligatorio solo para los casos de la tabla de design §9 (400,
   413, 415, 422, 502/503/504 y 500). 404, 405 y 406 se quedan con el formato por defecto de Spring.
6. El PDF subido no toca el disco: `fileSizeThreshold` del multipart es igual a `maxFileSize`, así que la parte se
   queda en memoria; el límite de 10 MiB ya acota el uso.

## Qué queda fuera

- Persistencia y PostgreSQL. El resultado no se guarda: cada `POST` procesa y responde.
- Docker Compose y la configuración para escuchar en otras interfaces que no sean `127.0.0.1`.
- Frontend.
- Revisión humana: el estado `NEEDS_REVIEW` se informa, pero no hay cola ni acciones de revisión.
- Procesamiento asíncrono, colas, límites de concurrencia y reintentos de aplicación (solo los del SDK).
- Autenticación y autorización de cualquier tipo.
- Evaluación con el dataset y comparación de modelos.
- Prompt caching, Batches API y streaming.
- 404/405/406 con formato y textos propios (es/en): se añadirán en el cambio de internacionalización.
- Internacionalización (es/en) de la API y del frontend: cambio posterior. En este cambio la API responde solo en
  español, pero los textos de los Problem Details ya salen de `messages.properties` con claves estables.
- OpenAPI/Swagger (springdoc). El contrato JSON se documenta en `design.md` y se fija con tests.
- Confianza numérica en la clasificación. La spec vigente expresa la duda con varios candidatos; añadir confianza y
  umbrales sería un cambio propio de `document-classification`.
- Cambiar el nombre de `ExtractionFailedException` para que sirva a la vez a la clasificación y a la extracción. Se
  reutiliza tal cual (ver la decisión 2 del diseño).
