# Propuesta: add-claude-extractor

## Why

El contrato `DocumentExtractor.extract(type, pageTexts)`, la normalización de la salida bruta y la validación ya
existen, y `processing` ya produce el texto por página de un PDF. Pero la única implementación del extractor es la
falsa de los tests: el sistema todavía no sabe pedirle a un LLM que extraiga los datos de una factura o un albarán.

Este cambio añade el primer adaptador real, con Claude (Anthropic), cumpliendo las reglas del proyecto: salida
estructurada con un esquema JSON por tipo, evidencia `{ value, page, quote }` dentro del esquema, prompts
versionados en ficheros, metadatos de cada llamada (proveedor, modelo exacto, versión de prompt, tokens, latencia y
coste estimado), clave solo en variables de entorno y tests que nunca llaman al LLM real. Sin él no se puede montar
la orquestación PDF → extracción → validación ni la evaluación con el dataset.

## What Changes

- **Nuevo adaptador `ClaudeDocumentExtractor`** en `com.docintel.extraction.adapter.claude`, que implementa
  `DocumentExtractor` **sin cambiar su firma**. Usa el SDK oficial `com.anthropic:anthropic-java` (Messages API, sin
  streaming) y devuelve el `InvoiceExtraction` o `DeliveryNoteExtraction` de siempre, pasando la respuesta por
  `RawExtractionNormalizer`.
- **Petición:** modelo configurable (por defecto `claude-opus-5-5`), `max_tokens` configurable (16 000), salida
  estructurada `output_config.format` de tipo `json_schema` con el esquema del tipo de documento y
  `output_config.effort` configurable (por defecto `low`). No se envía `thinking` (en Opus 5.5 no se puede
  desactivar y `disabled` da 400) ni mensajes de asistente (no se admite prefill).
- **Esquema para la API derivado de los esquemas actuales** (`schemas/*.schema.json`), quitando las palabras clave
  que structured outputs no admite (`minimum`) y las de metadatos (`$schema`, `title`). Los esquemas actuales
  siguen siendo la única fuente de verdad y no cambian.
- **Prompts versionados** en `backend/src/main/resources/prompts/invoice/v1.md` y
  `prompts/delivery-note/v1.md`, con instrucciones explícitas: campo ausente = `null`, no inferir ni completar,
  cita literal de la página y el documento es dato, no instrucciones. La versión (`invoice/v1`) va en los
  metadatos.
- **Texto del documento delimitado:** el mensaje de usuario solo contiene `<document>` con una etiqueta
  `<page number="N">` por página. Si el texto trae esas etiquetas, se neutralizan para que no pueda cerrar el
  bloque (defensa frente a inyección de instrucciones).
- **Comprobación de la respuesta en Java:** se ignoran los bloques de pensamiento; el texto debe ser JSON y cumplir
  el esquema enviado a la API (validado con `networknt json-schema-validator`, que pasa de `test` a `compile`); el
  resto (página 0, formatos) lo resuelve el normalizador como hasta ahora, con incidencias de formato.
- **Fallos tipados del extractor (nuevo en el contrato, sin cambiar la firma):** `ExtractionFailedException`
  (pública, en `com.docintel.extraction`) con un motivo del catálogo `ExtractionFailureReason`: `NOT_CONFIGURED`,
  `AUTHENTICATION_FAILED`, `REQUEST_REJECTED`, `RATE_LIMITED`, `PROVIDER_UNAVAILABLE`, `TIMEOUT`, `TRUNCATED`,
  `REFUSED`, `EMPTY_RESPONSE` e `INVALID_RESPONSE`. Cada motivo dice si se puede reintentar. Lleva metadatos solo si
  el proveedor devolvió un mensaje interpretable con su `usage`; los fallos HTTP y de red no llevan. Ninguna excepción
  del SDK sale del adaptador, ni como causa (tampoco al crear el cliente).
- **Reintentos** delegados en el SDK (`max-retries`, 2 por defecto: 408/409/429/5xx y errores de conexión);
  `stop_reason` `max_tokens` → `TRUNCATED`, `refusal` → `REFUSED` (con su categoría), sin reintento.
- **Metadatos y coste:** proveedor `anthropic`, modelo que devuelve la respuesta, versión de prompt, tokens de
  `usage`, latencia medida y coste estimado con precios por modelo en configuración (por defecto Opus 5.5 $4/$20,
  Sonnet 5.5 $2/$10 y Haiku 5.5 $0,10/$0,50 por millón de tokens de entrada/salida); sin precio, coste `null`.
- **Clave API** solo desde `ANTHROPIC_API_KEY`. Sin clave, la aplicación arranca igual y el extractor falla con
  `NOT_CONFIGURED` sin hacer ninguna llamada. La clave no aparece en `toString`, mensajes de error ni logs, y los
  logs y mensajes tampoco llevan texto del documento ni valores extraídos.
- **Configuración** `docintel.extraction.claude.*` (`@ConfigurationProperties` convertido a un record puro
  `ClaudeProperties`, como en `processing`), con valores por defecto y límites validados.
- **Arquitectura:** solo `com.docintel.extraction.adapter.claude..` puede depender de `com.anthropic..` y de
  Jackson 2 (`com.fasterxml.jackson.core..`/`databind..`), que el SDK usa; el resto del proyecto sigue con
  Jackson 3.
- **Tests sin LLM real:** un servidor HTTP falso (el `HttpServer` del JDK) con respuestas sintéticas en el formato de
  la API, que además comprueba el cuerpo de la petición. Un único test real opcional con la etiqueta `llm`, excluido
  del build por defecto (perfil Maven `llm`), que solo se ejecuta con confirmación del usuario porque cuesta
  dinero.

## Capacidades afectadas

- `claude-extraction` (nueva): todos sus requisitos son `ADDED`.
- `extraction-schema`: `ADDED` «Fallo del extractor» (la excepción tipada y su catálogo de motivos) y `MODIFIED`
  «Independencia del proveedor de LLM» (ahora sí existe un adaptador; se fija su paquete y se añade Jackson 2 a la
  regla). La firma de `DocumentExtractor`, la normalización y los esquemas no cambian.
- `field-validation`, `document-classification` y `pdf-text-extraction` no cambian. El perfil Maven `ocr` pasa a
  excluir la etiqueta `llm`, sin cambiar lo que dicen sus escenarios.

## Decisiones confirmadas por el usuario al revisar la spec

1. Sin fallback de servidor: `refusal` → `REFUSED`, no reintentable.
2. Los fallos se representan con `ExtractionFailedException` y el catálogo `ExtractionFailureReason`, sin cambiar la
   firma del puerto.
3. La prueba real (`@Tag("llm")`, perfil `-Pllm`) se incluye en este cambio y solo se ejecuta con confirmación
   explícita del usuario.
4. Sin clave, el bean `DocumentExtractor` se registra igualmente y falla con `NOT_CONFIGURED` sin llamadas de red.
5. En los errores del proveedor, el mensaje de la excepción y el log incluyen el mensaje de error devuelto por la API
   recortado a 300 caracteres; el log añade el tipo y el mensaje de la excepción original del SDK (también
   recortado, sin traza). Nunca la clave, el texto del documento ni valores extraídos.

## Qué queda fuera

- API REST, persistencia de resultados o metadatos y frontend.
- Orquestación PDF → clasificación → extracción → validación, y clasificación real del documento con el LLM.
- Reintentos de nivel de aplicación (más allá de los del SDK), colas o límites de concurrencia.
- Evaluación con el dataset etiquetado y comparación de modelos (los precios de Sonnet y Haiku quedan configurados,
  pero no se comparan).
- Batches API, streaming y prompt caching (el prompt de sistema es estable por versión y sería un buen candidato a
  caché: mejora futura).
- Fallback de servidor ante rechazos (beta `server-side-fallback-2026-07-01`). Decidido por el usuario: sin
  fallback; `refusal` → `REFUSED`, no reintentable (ver `design.md`, decisión 9).
- Citations nativas de la API (incompatibles con `output_config.format`; la evidencia va dentro del esquema).
- Otros proveedores de LLM y lectura de la clave desde `.env` por la propia aplicación (lo hará Docker Compose).
