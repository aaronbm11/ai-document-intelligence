# Diseño: add-document-pipeline-api

## Contexto

- `processing.PdfTextExtractor.process(byte[], fileName)` devuelve `Processed(ProcessedDocument)` o
  `Rejected(RejectionCode, message)`. Un documento en el que no hay texto en ninguna página sale `Processed` con el
  aviso `NO_TEXT_IN_DOCUMENT`.
- `extraction` tiene `ClassificationResult` (candidatos + motivo), `RoutingDecision.of(...)` y `ExtractionService`,
  que solo llama al extractor con `EXTRACT`. También `ExtractionFailedException` (motivo, mensaje, metadatos
  opcionales, sin causa) y el adaptador `ClaudeDocumentExtractor`.
- `validation` tiene `InvoiceValidator` / `DeliveryNoteValidator` → `ValidationReport`.
- El módulo `document` está vacío («carga y gestión», según CLAUDE.md).
- `pom.xml` todavía no tiene starter web; Spring Boot 4.2 usa Jackson 3 (`tools.jackson`).

## Decisiones

### 1. Dónde vive cada pieza

| Pieza | Paquete | Por qué |
|-------|---------|---------|
| `DocumentClassifier`, `ClassifierOutput` | `com.docintel.extraction` | Junto a `ClassificationResult` y `DocumentExtractor`: es el mismo tipo de puerto hacia el LLM. |
| `ClaudeDocumentClassifier`, `ClaudeClassificationProperties` | `com.docintel.extraction.adapter.claude` | La regla ArchUnit vigente solo deja usar `com.anthropic..` en este paquete. |
| Config de Spring del clasificador | `com.docintel.extraction.adapter.claude.config` | Igual que la del extractor. |
| `DocumentPipeline` y su resultado | `com.docintel.document` | Ver abajo. |
| Controlador, DTOs, mapeo, `@RestControllerAdvice`, multipart | `com.docintel.document.api` | Único paquete con Spring Web. |
| Beans del pipeline | `com.docintel.document.config` | Igual que `processing.config`. |

**Módulo de la orquestación: `document`, no un módulo `pipeline` nuevo.** CLAUDE.md fija la lista de módulos y define
`document` como «carga y gestión»: recibir el PDF y llevarlo por el flujo es la carga, y la persistencia futura será
la gestión. Un módulo nuevo obligaría a cambiar CLAUDE.md (fuera de este cambio) y `ArchitectureTest.MODULES`.
`document` es la capa superior: usa la API pública de `processing`, `extraction` y `validation`, y nadie depende de
él.

Reglas ArchUnit nuevas:

1. Ninguna clase de `processing`, `extraction`, `validation`, `review` ni `evaluation` depende de
   `com.docintel.document..`.
2. Las clases del paquete `com.docintel.document` (sin subpaquetes) no dependen de `org.springframework..`,
   `jakarta..`, `tools.jackson..`, `com.fasterxml.jackson..` ni `com.anthropic..`.
3. Ninguna clase fuera de `com.docintel.document.api..` depende de `org.springframework.web..` ni de
   `jakarta.servlet..`.
4. Ninguna clase de `com.docintel.document..` depende de `com.docintel.extraction.adapter..`.

### 2. Contrato del clasificador y fallos

```java
public interface DocumentClassifier {
    ClassifierOutput classify(Map<Integer, String> pageTexts);
    static void checkRequest(Map<Integer, String> pageTexts) { ... } // no vacío, páginas ≥ 1, textos no nulos
}
public record ClassifierOutput(ClassificationResult classification, Optional<ExtractionMetadata> metadata) {}
```

- Los fallos usan la `ExtractionFailedException` vigente, con el mismo catálogo y la misma regla de metadatos.
  Alternativas descartadas:
  - Una `ClassificationFailedException` paralela duplica el catálogo y obliga al pipeline a traducir dos
    excepciones iguales.
  - Renombrar a `LlmCallFailedException` toca muchos ficheros y specs ya archivadas sin aportar comportamiento.
  El nombre queda algo impreciso; se documenta en el Javadoc y el posible renombrado queda para otro cambio.
- Los metadatos reutilizan `ExtractionMetadata`. La versión de prompt es `classification/v1`.
- No se añaden metadatos a `ClassificationResult`, para no cambiar el record del dominio ni sus escenarios.

### 3. Esquema de clasificación sin confianza (confirmado por el usuario)

Esquema (`schemas/classification.schema.json`, única copia; a la API se envía quitando `$schema` y `title`):

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "title": "Clasificación de un documento",
  "type": "object",
  "properties": {
    "candidates": { "type": "array", "items": { "enum": ["INVOICE", "DELIVERY_NOTE", "UNSUPPORTED"] } },
    "reason": { "type": "string" }
  },
  "required": ["candidates", "reason"],
  "additionalProperties": false
}
```

- La spec vigente de `document-classification` representa la clasificación con candidatos y motivo, sin confianza ni
  umbrales. La duda se expresa con varios candidatos, que el enrutado manda a `NEEDS_REVIEW`.
- Pedir una confianza numérica obligaría a inventar un umbral, y la confianza que declara el propio LLM está mal
  calibrada. Se deja fuera (confirmado por el usuario; se podrá reconsiderar en un cambio propio cuando la
  evaluación permita calibrarla).
- No se usan `minItems` ni `uniqueItems`, porque structured outputs los limita. Java comprueba la lista vacía y los
  duplicados al construir `ClassificationResult`; si falla, el resultado es `INVALID_RESPONSE`.

### 4. Adaptador de Claude para clasificar

- Una petición por clasificación (más los reintentos del SDK):
  - Modelo, `max_tokens` y `output_config.effort` de la configuración de clasificación.
  - `output_config.format` `json_schema` con el esquema anterior.
  - `system` = `prompts/classification/<versión>.md`.
  - Un único mensaje `user`, con `DocumentRenderer.render(pageTexts)`.
  - Clave en `x-api-key`.
  - Sin `thinking`, `temperature`, `top_p`, `top_k`, `tools` ni mensajes de asistente.
- La respuesta se interpreta con las mismas reglas que la extracción: `max_tokens` → `TRUNCATED`; `refusal` →
  `REFUSED`; otro motivo → `INVALID_RESPONSE`; sin texto → `EMPTY_RESPONSE`; no es JSON o no cumple el esquema →
  `INVALID_RESPONSE`. Los errores HTTP y de red se traducen con `ClaudeErrorMapper`.
- Además, falla con `INVALID_RESPONSE` (con metadatos) si la lista de candidatos está vacía, tiene duplicados o el
  `reason` está en blanco. El mensaje nunca copia el `reason`.
- Comparte con el extractor `ClaudeProperties` (clave, `base-url`, `timeout`, `max-retries`, `pricing`).
  `CostEstimator` pasa a recibir el modelo (`new CostEstimator(pricing, model)`); el extractor le pasa el suyo y su
  comportamiento no cambia.
- Cada adaptador crea su propio cliente con `ClaudeDocumentExtractor.createClient`. Son dos pools de OkHttp, un coste
  aceptable para una demo.
- Se permite sacar a una clase de paquete el código común (llamada, lectura del mensaje, interpretación del motivo de
  parada y logs), siempre que todos los tests actuales de `claude-extraction` pasen sin cambiar sus aserciones.
- `PromptCatalog` añade la carga de `prompts/classification/<versión>.md`, con la versión registrada
  `classification/<versión>`.
- Log INFO: candidatos (solo nombres del enum), modelo, versión de prompt, tokens, latencia y coste. **Nunca** el
  `reason`, porque puede citar el documento.

### 5. Modelo por defecto para clasificar: Haiku 5.5 (confirmado por el usuario)

| Modelo | $/MTok entrada/salida | Coste de una clasificación típica (2 000 tokens de entrada, 60 de salida) |
|--------|-----------------------|-----------------------------------------------------------------------------|
| `claude-opus-5-5` | 4 / 20 | 0,0092 $ |
| `claude-sonnet-5-5` | 2 / 10 | 0,0046 $ |
| `claude-haiku-5-5` | 0,10 / 0,50 | 0,00023 $ |

**Recomendación: `claude-haiku-5-5`**, con `effort` `low` y `max_tokens` 2048:

- Elegir entre tres clases con la cabecera del documento a la vista es una tarea sencilla.
- Cuesta unas 40 veces menos que Opus y responde antes.
- Si duda, la salida de varios candidatos lleva el documento a `NEEDS_REVIEW`, que es el camino seguro.
- La alternativa (Opus por coherencia con la extracción) no mejora nada que se pueda medir hoy. La evaluación futura
  podrá comparar los dos.

Notas sobre los parámetros:

- `max_tokens` 2048 deja margen si el modelo genera pensamiento sin que se le pida. El mínimo admitido (1024) podría
  dar `TRUNCATED`.
- Haiku 5.5 tiene `effort` `medium` por defecto; se envía `low` explícitamente.
- No se envía `thinking`, igual que en la extracción.

Configuración (`docintel.extraction.claude.classification.*`, record puro `ClaudeClassificationProperties`):

| Propiedad | Defecto | Límites |
|-----------|---------|---------|
| `model` | `claude-haiku-5-5` | `^[a-z0-9][a-z0-9.-]{0,99}$` |
| `max-tokens` | 2048 | 1024–32000 |
| `effort` | `low` | `low`, `medium`, `high` |
| `prompt-version` | `v1` | `^v[1-9][0-9]*$` |

La clave, la URL base, el tiempo máximo, los reintentos y los precios son los de `docintel.extraction.claude.*`.

### 6. Extracto para clasificar

- El pipeline clasifica con un extracto:
  - las primeras `max-pages` páginas **con texto** (origen `NATIVE` u `OCR`), con su número real;
  - cada una cortada a `max-chars-per-page` unidades UTF-16, sin partir un par sustituto.
- Defectos: 2 páginas y 4 000 caracteres por página, unos 8 000 caracteres (≈ 2 500 tokens).
- Configuración: `docintel.document.classification-excerpt.max-pages` (1–50) y `.max-chars-per-page` (500–100 000).
- Por qué así:
  - El tipo de documento se decide por la cabecera («FACTURA», «ALBARÁN»), que está en la primera página.
  - Sin límite, un PDF de 50 páginas mandaría unos 40 000 tokens solo para clasificar (0,16 $ con Opus).
  - Contar solo las páginas con texto evita clasificar un extracto vacío cuando la primera página es un escaneo que
    falló.
- La extracción y la validación siempre reciben el texto completo, así que una cita de la página 5 se comprueba
  contra la página 5.

### 7. Resultado del pipeline

```java
public sealed interface PipelineResult {
    record Rejected(RejectionCode code, String message) implements PipelineResult {}
    record Failed(PipelineStage stage, ExtractionFailureReason reason, String message, LlmUsage usage) implements PipelineResult {}
    record Completed(PipelineOutcome outcome, DocumentStatus status, ProcessedDocument processing,
                     Optional<ClassificationResult> classification, Optional<ExtractionResult> extraction,
                     Optional<ValidationReport> validation, LlmUsage usage) implements PipelineResult {}
}
enum PipelineStage { CLASSIFICATION, EXTRACTION }
enum PipelineOutcome { EXTRACTED, UNSUPPORTED, AMBIGUOUS, NO_TEXT }
enum DocumentStatus { VALID, NEEDS_REVIEW, UNSUPPORTED }
record LlmCall(PipelineStage stage, ExtractionMetadata metadata) {}
record LlmUsage(List<LlmCall> calls) { totalInputTokens(); totalOutputTokens(); totalLatencyMillis(); totalEstimatedCostUsd(); }
```

Invariantes de `Completed` (se comprueban en el constructor):

| `outcome` | `status` | clasificación | extracción y validación | llamadas |
|-----------|----------|---------------|-------------------------|----------|
| `EXTRACTED` | la decisión de la validación | sí, con un único candidato `INVOICE` o `DELIVERY_NOTE` | sí, y `extraction.type()` es ese candidato | las que haya |
| `UNSUPPORTED` | `UNSUPPORTED` | sí, `[UNSUPPORTED]` | no | las que haya |
| `AMBIGUOUS` | `NEEDS_REVIEW` | sí, con varios candidatos | no | las que haya |
| `NO_TEXT` | `NEEDS_REVIEW` | no | no | ninguna |

Totales de `LlmUsage`:

- Son la suma de las llamadas con metadatos.
- El coste total es `null` si alguna llamada tiene coste `null`, y `0` si no hay llamadas.
- Solo se registran las llamadas que traen metadatos. Los adaptadores reales siempre los traen (también en los
  fallos con `usage`); los fakes pueden no traerlos.

**Fallos del LLM:**

- El pipeline captura `ExtractionFailedException` y devuelve `Failed`, con:
  - la etapa en la que ocurrió;
  - el motivo;
  - el mensaje de la excepción (solo para el log; la API no lo devuelve);
  - las llamadas acumuladas, incluida la fallida si trae metadatos.
- Cualquier otra excepción se propaga (la API responde 500).

### 8. Contrato JSON de la respuesta 200

Reglas:

- **camelCase**, con los mismos nombres de campo que el dominio y los esquemas de extracción.
- **Importes, cantidades, precios, porcentajes y pesos como cadena** con `BigDecimal.toPlainString()`, conservando
  la escala del documento (`"181.50"`, `"100"`, `"21"`). Por qué cadena y no número:
  - `JSON.parse` del frontend (TypeScript) convierte los números en `double`, con lo que pierde la escala
    (`181.50` → `181.5`) y puede perder precisión.
  - La cadena es exacta y no depende de la configuración de Jackson.
  - `toPlainString()` evita la notación `1E+3`.
- **Costes** como cadena con `stripTrailingZeros().toPlainString()` (`"0.0118"`, `"0"`). El coste no tiene escala de
  documento, y los ceros que arrastra la multiplicación (`0.011800`) solo ensucian.
- **Fechas** como cadena ISO 8601 (`"2026-11-27"`).
- `packageCount` es número entero y `receiptSignaturePresent` es `true` o `null`.
- **Campo ausente**: siempre `{"value": null, "page": null, "quote": null}`, nunca se omite. Las claves con `null` se
  serializan siempre.
- **Contenido generado por el LLM:** el `reason` de la clasificación es texto libre del modelo, normalmente en
  español, y se devuelve tal cual: no se traduce ni se resuelve con `MessageSource`. El cambio de internacionalización
  decidirá qué hacer con él (pedirlo en el idioma del usuario, dejarlo como está o no mostrarlo).
- El JSON **no incluye** el texto de las páginas. Solo sale texto del documento en las citas, los `rawValue` de las
  incidencias de formato, el `reason` de la clasificación y los mensajes de los hallazgos.
- Los DTOs son `record` en `document.api`. El mapeo es explícito (`DocumentResponseMapper`), sin anotaciones de
  Jackson sobre el dominio.

Ejemplo: factura `F-2026/001`, clasificada con Haiku y extraída con Opus. Se abrevia con `…`; la versión completa es
el fichero de test `document-api/invoice-f-2026-001.response.json`.

```json
{
  "status": "VALID",
  "outcome": "EXTRACTED",
  "documentType": "INVOICE",
  "classification": { "candidates": ["INVOICE"], "reason": "Contiene 'FACTURA Nº F-2026/001'" },
  "extraction": {
    "type": "INVOICE",
    "fields": {
      "number": { "value": "F-2026/001", "page": 1, "quote": "FACTURA Nº F-2026/001" },
      "series": { "value": null, "page": null, "quote": null },
      "issueDate": { "value": "2026-11-27", "page": 1, "quote": "Fecha: 27/11/2026" },
      "dueDate": { "value": null, "page": null, "quote": null },
      "taxableBase": { "value": "150.00", "page": 1, "quote": "Base imponible 150,00" },
      "total": { "value": "181.50", "page": 1, "quote": "TOTAL 181,50" },
      "currency": { "value": null, "page": null, "quote": null },
      "paymentMethod": { "value": null, "page": null, "quote": null },
      "issuer": {
        "name": { "value": "Suministros Levante SL", "page": 1, "quote": "Suministros Levante SL" },
        "taxId": { "value": "B12345674", "page": 1, "quote": "NIF B-12345674" },
        "address": { "value": "C/ Mayor 1, Valencia", "page": 1, "quote": "C/ Mayor 1, Valencia" }
      },
      "recipient": { "name": { … }, "taxId": { … }, "address": { "value": null, "page": null, "quote": null } },
      "lines": [
        { "description": { "value": "Tornillos M6", "page": 1, "quote": "Tornillos M6" },
          "quantity": { "value": "100", "page": 1, "quote": "Tornillos M6 100" },
          "unitPrice": { "value": "1.00", "page": 1, "quote": "Tornillos M6 100 1,00" },
          "amount": { "value": "100.00", "page": 1, "quote": "Tornillos M6 100 1,00 100,00" } },
        { … }
      ],
      "taxBreakdown": [
        { "base": { "value": "150.00", … }, "rate": { "value": "21", … }, "amount": { "value": "31.50", … } }
      ],
      "withholding": { "base": { "value": null, … }, "rate": { … }, "amount": { … } }
    },
    "formatIssues": []
  },
  "validation": { "decision": "VALID", "findings": [] },
  "processing": {
    "fileName": "factura.pdf",
    "sizeBytes": 1834,
    "pageCount": 1,
    "ocrPages": [],
    "pages": [ { "number": 1, "source": "NATIVE", "ocrDpi": null } ],
    "warnings": [],
    "durationMillis": 37
  },
  "llm": {
    "calls": [
      { "stage": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5",
        "promptVersion": "classification/v1", "inputTokens": 1000, "outputTokens": 50,
        "latencyMillis": 800, "estimatedCostUsd": "0.000125" },
      { "stage": "EXTRACTION", "provider": "anthropic", "model": "claude-opus-5-5",
        "promptVersion": "invoice/v1", "inputTokens": 1200, "outputTokens": 350,
        "latencyMillis": 2300, "estimatedCostUsd": "0.0118" }
    ],
    "totalInputTokens": 2200,
    "totalOutputTokens": 400,
    "totalLatencyMillis": 3100,
    "totalEstimatedCostUsd": "0.011925"
  }
}
```

Formas de los objetos anidados:

- Hallazgo: `{"code": "TOTAL_INCOHERENTE", "severity": "ERROR", "path": "total", "message": "…"}`.
- Incidencia de formato: `{"path", "rawValue", "page", "quote"}`.
- Aviso del procesado: `{"code": "OCR_UNAVAILABLE", "page": 2, "message": "…"}`.
- Albarán: `extraction.type` es `DELIVERY_NOTE` y `fields` lleva los campos de `DeliveryNoteExtraction`
  (`supplier`/`customer` con `name` y `taxId`; líneas con `articleCode`, `description`, `quantity`, `unit`,
  `unitPrice` y `amount`).

Cuando no hay extracción (`UNSUPPORTED`, `AMBIGUOUS` o `NO_TEXT`):

- `extraction` y `validation` son `null`.
- `documentType` es `"UNSUPPORTED"` con `UNSUPPORTED`, y `null` con `AMBIGUOUS` o `NO_TEXT`.
- Con `NO_TEXT`, `classification` es `null` y `llm` es `{"calls": [], "totalInputTokens": 0, "totalOutputTokens": 0,
  "totalLatencyMillis": 0, "totalEstimatedCostUsd": "0"}`.

**UNSUPPORTED, ambiguo y sin texto devuelven 200, no un error HTTP.** La petición era correcta y el sistema hizo su
trabajo: el resultado de negocio es «no es una factura ni un albarán» o «necesita una persona». Un código 4xx haría
que el cliente lo tratara como un fallo suyo y perdería la clasificación, el motivo y el coste, que el frontend
necesita para mostrarlo y mandarlo a revisión.

### 9. Problem Details (códigos de entrada y `detail` fijo confirmados por el usuario)

- `application/problem+json`, con `type`, `title`, `status`, `detail` e `instance` (la ruta de la petición,
  `/api/documents`), más estas extensiones:
  - en los rechazos del PDF, `code` (el `RejectionCode`);
  - en los fallos del LLM, `stage`, `reason` y `retryable`.
- El advice extiende `ResponseEntityExceptionHandler`, así que las excepciones de Spring MVC también salen como
  Problem Details. Se sobrescriben las que este cambio fija.
- `type` usa URN (`urn:docintel:problem:<slug>`): es estable y deja claro que no es una URL que se pueda abrir
  (RFC 9457 §4 permite URIs no resolubles). El `title` y el `detail` de cada `type` son textos fijos en español
  (tabla de textos, más abajo); nunca se copia el mensaje de una excepción ni el del procesado.

| Caso | Estado | `type` slug | Extensiones |
|------|--------|-------------|-------------|
| Falta la parte `file` (`MissingServletRequestPartException`), o el multipart está mal formado (`MultipartException` que no sea `MaxUploadSizeExceededException`) | 400 | `invalid-request` | — |
| `Content-Type` distinto de `multipart/form-data` | 415 | `unsupported-media-type` | — |
| Fichero que supera el límite de multipart (`MaxUploadSizeExceededException`), o `TOO_LARGE` de processing | 413 | `file-too-large` | `code: TOO_LARGE` |
| `NOT_A_PDF`, `ENCRYPTED`, `UNREADABLE`, `NO_PAGES`, `TOO_MANY_PAGES` | 422 | `file-` + código en kebab (`file-not-a-pdf`, `file-encrypted`, `file-unreadable`, `file-no-pages`, `file-too-many-pages`) | `code` |
| `NOT_CONFIGURED` | 503 | `llm-not-configured` | `stage`, `reason`, `retryable` |
| `AUTHENTICATION_FAILED`, `REQUEST_REJECTED`, `TRUNCATED`, `REFUSED`, `EMPTY_RESPONSE`, `INVALID_RESPONSE` | 502 | `llm-` + motivo en kebab | ídem |
| `RATE_LIMITED`, `PROVIDER_UNAVAILABLE` | 503 + `Retry-After: 30` | `llm-rate-limited`, `llm-provider-unavailable` | ídem |
| `TIMEOUT` | 504 + `Retry-After: 30` | `llm-timeout` | ídem |
| Cualquier otra excepción | 500 | `internal-error` | — |

**Alcance (confirmado por el usuario):** el formato y los textos propios son obligatorios solo para los casos de esta
tabla (400, 413, 415, 422, 502/503/504 y 500). 404, 405 y 406 salen con el formato por defecto de Spring; 404/405/406
con formato y textos propios (es/en) se añadirán en el cambio de internacionalización.

Textos fijos por `type`. Los `title` y los `detail` se comparan con igualdad exacta en los tests. Cada texto tiene
una clave de mensaje estable `problem.<slug>.title` / `problem.<slug>.detail` (por ejemplo
`problem.file-unreadable.detail`), que el cambio de internacionalización reutilizará para el inglés:

| `type` slug | Claves | `title` | `detail` |
|-------------|--------|---------|----------|
| `invalid-request` | `problem.invalid-request.title`, `problem.invalid-request.detail` | Petición no válida | La petición debe ser multipart/form-data con el fichero PDF en la parte 'file'. |
| `unsupported-media-type` | `problem.unsupported-media-type.title`, `problem.unsupported-media-type.detail` | Tipo de contenido no admitido | La petición debe enviarse como multipart/form-data. |
| `file-too-large` | `problem.file-too-large.title`, `problem.file-too-large.detail` | Fichero demasiado grande | El fichero supera el tamaño máximo permitido. |
| `file-not-a-pdf` | `problem.file-not-a-pdf.title`, `problem.file-not-a-pdf.detail` | El fichero no es un PDF | El fichero no empieza por la firma %PDF- de un documento PDF. |
| `file-encrypted` | `problem.file-encrypted.title`, `problem.file-encrypted.detail` | PDF protegido con contraseña | El PDF exige una contraseña para abrirse. |
| `file-unreadable` | `problem.file-unreadable.title`, `problem.file-unreadable.detail` | PDF ilegible | El PDF está dañado o no se puede leer. |
| `file-no-pages` | `problem.file-no-pages.title`, `problem.file-no-pages.detail` | PDF sin páginas | El PDF no tiene ninguna página. |
| `file-too-many-pages` | `problem.file-too-many-pages.title`, `problem.file-too-many-pages.detail` | Demasiadas páginas | El PDF supera el número máximo de páginas permitido. |
| `llm-not-configured` | `problem.llm-not-configured.title`, `problem.llm-not-configured.detail` | Proveedor de LLM no configurado | El servicio no está configurado: falta la clave del proveedor de LLM. |
| `llm-authentication-failed` | `problem.llm-authentication-failed.title`, `problem.llm-authentication-failed.detail` | Credenciales rechazadas por el proveedor de LLM | El proveedor de LLM rechazó las credenciales configuradas. |
| `llm-request-rejected` | `problem.llm-request-rejected.title`, `problem.llm-request-rejected.detail` | Petición rechazada por el proveedor de LLM | El proveedor de LLM rechazó la petición. |
| `llm-rate-limited` | `problem.llm-rate-limited.title`, `problem.llm-rate-limited.detail` | Límite de peticiones del proveedor de LLM | El proveedor de LLM ha alcanzado su límite de peticiones. Inténtalo más tarde. |
| `llm-provider-unavailable` | `problem.llm-provider-unavailable.title`, `problem.llm-provider-unavailable.detail` | Proveedor de LLM no disponible | El proveedor de LLM no está disponible. Inténtalo más tarde. |
| `llm-timeout` | `problem.llm-timeout.title`, `problem.llm-timeout.detail` | Tiempo agotado con el proveedor de LLM | El proveedor de LLM no respondió a tiempo. Inténtalo más tarde. |
| `llm-truncated` | `problem.llm-truncated.title`, `problem.llm-truncated.detail` | Respuesta del LLM incompleta | La respuesta del proveedor de LLM se cortó antes de terminar. |
| `llm-refused` | `problem.llm-refused.title`, `problem.llm-refused.detail` | El LLM rechazó el documento | El modelo rechazó procesar el documento. |
| `llm-empty-response` | `problem.llm-empty-response.title`, `problem.llm-empty-response.detail` | Respuesta del LLM vacía | El proveedor de LLM devolvió una respuesta vacía. |
| `llm-invalid-response` | `problem.llm-invalid-response.title`, `problem.llm-invalid-response.detail` | Respuesta del LLM no válida | La respuesta del proveedor de LLM no tiene el formato esperado. |
| `internal-error` | `problem.internal-error.title`, `problem.internal-error.detail` | Error interno | Error interno al procesar el documento |

**Dónde viven los textos: `MessageSource` desde ya (entra en la tarea 9.2).**

- Los `title` y `detail` se resuelven con el `MessageSource` que Spring Boot autoconfigura a partir de
  `src/main/resources/messages.properties` (UTF-8, en español, con las claves de la tabla). No hay cadenas sueltas
  en el código: el advice solo conoce claves.
- Cada texto se resuelve con `messageSource.getMessage(clave, null, locale)`, **sin argumentos**. Sin argumentos (y
  con `alwaysUseMessageFormat` en `false`, el valor por defecto) el texto no pasa por `MessageFormat`, que se comería
  las comillas simples de `'file'` en `problem.invalid-request.detail`.
- `ResponseEntityExceptionHandler` solo resuelve con el `MessageSource` sus propias claves (`problemDetail.*`). Las
  claves `problem.<slug>.*` no las ve: las resuelve el advice, tanto en sus `@ExceptionHandler` como en los métodos
  heredados que sobrescribe (falta la parte, `Content-Type` no admitido, tamaño superado), donde fija `type`, `title`
  y `detail` en vez de dejar los de Spring.
- Se fija `spring.messages.fallback-to-system-locale=false` y el advice resuelve con `Locale` español fijo. Así la
  respuesta no depende del idioma del sistema ni de `Accept-Language`, que este cambio no atiende.
- Por qué `MessageSource` y no una clase Java con constantes: cuesta lo mismo (un fichero y una llamada por texto),
  `ResponseEntityExceptionHandler` ya sabe usarlo para los `ProblemDetail`, y el cambio de internacionalización solo
  tendrá que añadir `messages_en.properties` y la resolución del idioma, sin tocar el advice ni mover textos. Una
  clase de constantes obligaría a rehacer ese trabajo después.
- Un test unitario comprueba que cada clave de la tabla existe en `messages.properties` y no está en blanco.

Justificación:

- **422 para los rechazos del PDF, no 415.** La petición sí usa el tipo de medio admitido (`multipart/form-data`), y
  el tipo del fichero no se decide por su `Content-Type` declarado sino por su firma. 415 queda para el
  `Content-Type` de la petición. 422 significa «se recibió y se entiende, pero este contenido no se puede procesar»,
  y el `code`/`type` dice por qué.
- **415 para una petición que no es multipart**, aunque el encargo hablaba de 400 para «multipart mal formado». Un
  `Content-Type` `application/json` no es un multipart mal formado: es otro tipo de medio, y 415 es su código HTTP.
  Un multipart con el `boundary` roto o sin la parte `file` sí da 400.
- **502 cuando el proveedor no ha dado una respuesta utilizable** (credenciales rechazadas, petición rechazada,
  salida truncada, rechazo del modelo, respuesta vacía o no válida). No es culpa del cliente y reintentar lo mismo no
  lo arregla.
- **503 cuando el servicio no está disponible**: el proveedor está saturado o caído (reintentable) o falta la clave
  (no reintentable, sin `Retry-After`).
- **504 si se agota el tiempo.**
- **`Retry-After: 30`** (segundos, fijo) solo cuando `retryable()` es `true`. El SDK ya ha hecho sus reintentos y no
  expone el `retry-after` del proveedor.
- **`detail` fijo en español por motivo.** No se devuelve el mensaje de la `ExtractionFailedException`, que puede
  llevar el mensaje de error de la API del proveedor. Ese mensaje ya queda en el log del adaptador.
- **`detail` fijo también en los rechazos del PDF.** El mensaje de `Rejected` no se devuelve: `PdfTextExtractor`
  añade a `UNREADABLE` el nombre simple de la excepción del parser («El PDF no se puede leer: IOException»). Ese
  mensaje no se toca (`processing` no cambia) y solo puede ir al log de `DocumentPipeline` junto al código.
- **`MultipartException` → 400.** Con Tomcat real, un multipart con el `boundary` roto llega como una
  `MultipartException` genérica, que sin un manejador propio acabaría en 500. El advice la mapea a 400
  `invalid-request`; `MaxUploadSizeExceededException`, que es una subclase, se maneja antes y da 413.
- **500 sin detalles internos.** El `detail` es fijo («Error interno al procesar el documento») y no lleva el nombre
  de la excepción, su mensaje ni trazas. El log ERROR registra solo el nombre de la clase de la excepción, sin
  mensaje ni traza, porque el mensaje podría contener texto del documento.
- **Bean Validation no aplica aquí.** La única entrada es una parte multipart: Spring ya devuelve 400 si falta y
  `processing` valida su contenido con rechazos tipados. No hay un DTO de entrada que anotar. Añadir una restricción
  propia solo duplicaría la comprobación de `processing`, que es la que fija la spec.

### 10. Tamaño máximo alineado con processing

- `document.api` declara un bean `MultipartConfigElement` calculado a partir de `ProcessingProperties`:
  - `maxFileSize` = `maxFileSizeBytes` (10 485 760 por defecto);
  - `maxRequestSize` = `maxFileSizeBytes + 1 048 576`, para dejar margen a las cabeceras del multipart;
  - `fileSizeThreshold` = `maxFileSizeBytes` (confirmado por el usuario). Con el valor por defecto (0), Tomcat
    escribe cada parte subida en un fichero temporal, es decir, el PDF del cliente tocaría el disco. Con el umbral
    igual al máximo, la parte se queda siempre en memoria; el límite de 10 MiB por fichero ya acota ese uso, y la demo
    es de un solo usuario.

  Al existir ese bean, la autoconfiguración de multipart de Spring Boot no crea la suya (se verifica en la tarea 1),
  así que solo hay un sitio que cambiar: `docintel.processing.max-file-size`.
- Un fichero que supera el límite produce `MaxUploadSizeExceededException` → 413.
- Si aun así `processing` devuelve `TOO_LARGE` (por ejemplo, porque la configuración no coincide), también es 413.

### 11. Protección de la demo frente al coste (`server.address=127.0.0.1` confirmado por el usuario)

Cada `POST` puede costar dinero (≈ 0,04 $ por una factura de una página con Opus para extraer). No hay
autenticación (fuera de alcance), así que se protege así:

1. **Sin clave no hay llamadas.** El bean del clasificador se registra igualmente y falla con `NOT_CONFIGURED` antes
   de la red. La API responde 503 `llm-not-configured`.
2. **Nada llega al LLM si no hace falta:**
   - un PDF rechazado no se clasifica;
   - un documento sin texto no se clasifica;
   - `UNSUPPORTED` y los ambiguos no se extraen.
3. **La clasificación es barata:** se hace con un extracto y con Haiku.
4. **Solo se escucha en local:** `server.address=127.0.0.1` en `application.properties`, para que la API no sea
   accesible desde la red local. Docker Compose lo cambiará en su propio cambio.
5. **Coste visible:** cada respuesta 200 lleva el coste estimado, y cada petición deja en el log una línea con los
   tokens y el coste totales.

### 12. Logs

Una línea por petición en `DocumentPipeline`:

- INFO al completar: resultado, estado, tipo, número de páginas, número de páginas con OCR, códigos de aviso, tokens,
  latencias y coste total.
- WARN si falla: etapa, motivo, tokens y coste acumulados.
- INFO si se rechaza el PDF: código.

**Nunca** van en el log el texto de las páginas, las citas, los valores extraídos, el `reason`, el nombre del
fichero, la clave ni trazas. El controlador no añade logs.

### 13. Starter web y tests

- **Dependencias.** Spring Boot 4 separó los starters por tecnología: se espera `spring-boot-starter-webmvc` (y
  `spring-boot-starter-webmvc-test` para `@WebMvcTest`/`MockMvcTester`), con `spring-boot-starter-web` como nombre
  heredado. La tarea 1.1 lo comprueba en Maven Central para la versión 4.2.0 y usa el nombre no obsoleto.
- **Pipeline.** Se prueba sin Spring:
  - `PdfTextExtractor` real con `FakeOcrEngine`;
  - `FakeDocumentClassifier` (nuevo, en test) y `FakeDocumentExtractor`, este con una opción nueva para adjuntar
    metadatos;
  - PDF generados con `TestPdfs`.
- **API.** `@WebMvcTest` del controlador y el advice, con un `DocumentPipeline` real montado con esos fakes en una
  `@TestConfiguration`, sin Mockito. Se comprueban el JSON exacto, los Problem Details y los códigos de estado.
- **Servidor real.** `MockMvc` no aplica los límites de multipart ni analiza el multipart como Tomcat, así que el
  413 por tamaño y el multipart mal formado se prueban con `@SpringBootTest(webEnvironment = RANDOM_PORT)`,
  `docintel.processing.max-file-size=1KB` y el `HttpClient` del JDK contra `http://127.0.0.1:<local.server.port>`
  (no `localhost`, que puede resolver a `::1` y el servidor solo escucha en `127.0.0.1`).
- **Fakes aislados.** El contexto de `@WebMvcTest` se reutiliza entre tests, así que cada test usa fakes nuevos o
  reiniciados (por ejemplo, un soporte de test que los recrea en `@BeforeEach` y del que el pipeline los toma).
- **Extremo a extremo.** `@SpringBootTest` + `@AutoConfigureMockMvc` + `FakeAnthropicApi` (pasa a ser público, igual
  que `ClaudeResponses`), con una respuesta grabada de clasificación y otra de extracción.
- **Prueba real.** `ClaudeClassifierLiveSmokeTest` con `@Tag("llm")`, que solo se ejecuta con confirmación del
  usuario. Cuesta menos de 0,001 $ con Haiku y es la única forma de confirmar que Haiku 5.5 acepta la petición
  (`effort` `low`, `json_schema`, sin `thinking`).

## Riesgos

- **Tomcat y las subidas grandes (`server.tomcat.max-swallow-size`).** Tras rechazar una subida, Tomcat lee y
  descarta el resto del cuerpo solo hasta `max-swallow-size` (2 MB por defecto); si queda más, cierra la conexión y
  algunos clientes ven un corte en vez del 413. Con el límite de 10 MiB, un fichero de 11 MiB deja 1 MiB sin leer y
  recibe el 413; uno mucho mayor (por ejemplo 50 MiB) puede ver el corte. **Decisión: no se configura** en este
  cambio. Poner `-1` obligaría a Tomcat a leer subidas de cualquier tamaño solo para descartarlas, y la demo es local
  y de un solo usuario. Los tests de 413 usan un límite de 1 KB, por debajo del umbral. Si el frontend necesita
  mostrar siempre el 413, se valorará en su propio cambio.
- **Peticiones lentas.** Una petición síncrona puede tardar hasta `timeout × (max-retries + 1)` por llamada y ocupa
  un hilo de servlet. Es aceptable en una demo local de un solo usuario; lo asíncrono queda fuera.
- **Calidad de Haiku en documentos dudosos** (albarán-factura, proforma). Si se equivoca dando un solo candidato,
  el documento se extrae con el tipo equivocado. La validación suele marcarlo como `NEEDS_REVIEW` por campos
  obligatorios ausentes, pero no siempre. Se mitiga con la evaluación futura y con la configuración del modelo.
- **Código compartido con el extractor.** Refactorizar el adaptador puede romper comportamientos ya especificados.
  Se mitiga exigiendo que los tests actuales de `claude-extraction` pasen sin cambiar sus aserciones.
- **Precio de Haiku desactualizado.** Solo afecta al coste estimado, que es configurable.

## Pendientes para cambios futuros

- 404/405/406 con formato y textos propios (es/en): se añadirán en el cambio de internacionalización.
- Persistir el resultado y exponer `GET /api/documents/{id}`.
- Confianza en la clasificación, si la evaluación demuestra que aporta.
- Límite de concurrencia y procesamiento asíncrono.
- Renombrar `ExtractionFailedException` a un nombre común para todas las llamadas al LLM.
