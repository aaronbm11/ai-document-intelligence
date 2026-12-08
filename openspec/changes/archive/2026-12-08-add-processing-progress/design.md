# Diseño: add-processing-progress

## Contexto

`DocumentController` llama a `DocumentService.submit`, que recorre el pipeline en el hilo de la petición y responde al
terminar. Este cambio añade avisos durante ese recorrido, sin cambiar lo que se procesa ni lo que se guarda.

Lo marcado como **comprobado** se ha probado en un proyecto aparte con Spring Boot 4.2.0 y Tomcat reales.

## Decisión 1: la misma ruta, con `Accept: text/event-stream`

| Opción | A favor | En contra |
|---|---|---|
| **Misma ruta, según `Accept`** | Es la misma operación con otro formato. No hay rutas ni errores nuevos | Hay que fijar qué pasa con `*/*` |
| Ruta propia | No hay que negociar el formato | Otra ruta para lo mismo, junto a `/api/documents/{id}` |
| Trabajo asíncrono que se consulta | Aguanta cortes y recargas | Estado de los trabajos, caducidad, limpieza y sondeo. Demasiado para una demo local |

Son dos métodos del controlador con distinto `produces`. **Comprobado:** con `*/*` o sin `Accept`, Spring empata los dos y
gana `application/json` por orden alfabético del tipo, no por el orden de los métodos. Un escenario lo fija, porque es lo
que protege a los clientes actuales.

`Accept: text/*` deja de dar 406 y recibe el flujo, porque ese rango lo admite.

El `detail` del 406 decía que la API solo responde con `application/json`, y ya no es cierto. Pasa a ser uno válido para todas
las rutas; su `type` y su `title` no cambian:

| Idioma | `problem.not-acceptable.detail` |
|---|---|
| es | La API no puede responder en ninguno de los formatos pedidos en la cabecera Accept. |
| en | The API cannot respond in any of the formats requested in the Accept header. |

## Decisión 2: avisos con una interfaz propia

En `com.docintel.document`, sin Spring:

- `ProcessingStep`, interfaz sellada: `PdfReading`, `Ocr(page, pageCount)`, `Classification(Optional<LlmModel>)`,
  `Extraction(DocumentType, Optional<LlmModel>)` y `Validation`.
- `ProgressListener`, con `onStep(ProcessingStep)`.
- `DocumentPipeline.process` y `DocumentService.submit` ganan una versión con `ProgressListener`. Las actuales equivalen a
  pasar uno que no hace nada.

El pipeline envuelve al que escucha: si lanza una excepción, registra una línea WARN con el nombre de la clase y deja de
avisarle.

**OCR.** El pipeline no sabe qué página se está leyendo, pero `PdfTextExtractor` sí. Gana una versión de
`process(byte[], String, OcrListener)`, donde `OcrListener` es una interfaz de `processing` con
`onOcrPage(page, pageCount)`. Avisa después de calcular el DPI y antes de renderizar. Así, una página demasiado grande, que
no pasa por el OCR, no genera aviso. Es barato y útil: en un escaneo largo, el OCR puede ser lo que más tarda.

**Modelo.** `DocumentClassifier` y `DocumentExtractor` ganan `default Optional<LlmModel> model()`, vacío por defecto, y los
adaptadores de Claude devuelven `anthropic` y el modelo configurado. `LlmModel(provider, model)` vive en `extraction` y no
admite textos en blanco. Los puertos siguen siendo interfaces funcionales. El modelo exacto que respondió sigue en
`llm.calls` del documento final.

**Extracción.** Para avisar solo si va a ocurrir, el pipeline consulta antes `RoutingDecision.of(classification)`, que es
una función pura.

**No hay paso de guardado.** Dura milésimas y el evento `document` ya significa que está guardado.

## Decisión 3: el flujo se escribe en el hilo de la petición

El controlador escribe cada evento en la respuesta y la vacía (`flushBuffer`), en el mismo hilo que hoy espera al LLM. No
usa `SseEmitter` ni un grupo de hilos. Eso resuelve sin código propio casi todo lo delicado:

| Asunto | Con el hilo de la petición |
|---|---|
| Idioma | `LocaleContextHolder` sigue disponible |
| Multipart | Los bytes se leen antes de abrir el flujo y no cambian de hilo |
| Límite asíncrono del servidor | No se aplica. **Comprobado** con un límite de 100 ms y un flujo de 1,5 s |
| Trabajos simultáneos | Los limita Tomcat (200 hilos por defecto), como hoy. Al superarlos, la petición espera |
| Transacciones | Ninguna abierta durante el LLM, como hoy |
| Parada | Tomcat espera a las peticiones activas. **Comprobado** |

**Alternativa descartada:** `SseEmitter` con un ejecutor. Libera el hilo de Tomcat, pero obliga a decidir el tamaño del
grupo, la cola, el error al llenarse, el tiempo límite y cómo pasar el idioma. Con una persona usando la demo no aporta
nada. Un límite solo para el flujo tampoco protegería, porque la subida normal no lo tiene.

## Decisión 4: eventos

Cada evento son dos líneas, `event:` y `data:` con el JSON en una sola línea, más una línea en blanco. Los escribe una
clase de `document.api`, `ProgressStream`, con el `JsonMapper` de Spring.

| Evento | `data` |
|---|---|
| `step` | `{"step": "PDF_READING"}` |
| `step` | `{"step": "OCR", "page": 2, "pageCount": 3}` |
| `step` | `{"step": "CLASSIFICATION", "provider": "anthropic", "model": "claude-haiku-5-5"}` |
| `step` | `{"step": "EXTRACTION", "documentType": "INVOICE", "provider": "anthropic", "model": "claude-opus-5-5"}` |
| `step` | `{"step": "VALIDATION"}` |
| `document` | `{"created": true, "location": "/api/documents/<id>", "document": {…}}` |
| `error` | El Problem Details, con su `status` |

- `CLASSIFICATION` y `EXTRACTION` coinciden con `stage` de los errores y de `llm.calls`, para que el frontend pueda
  marcar el paso que falló.
- `created` sustituye a la diferencia entre 201 y 200. En un duplicado es `false` y `location` es `null`, igual que hoy no
  hay cabecera `Location`.
- Si el modelo no se conoce, `provider` y `model` son `null`.

Ejemplo con una factura nueva (el documento, abreviado):

```
HTTP/1.1 200
Content-Type: text/event-stream
Cache-Control: no-store
Content-Language: es
Vary: Accept-Language

event: step
data: {"step":"PDF_READING"}

event: step
data: {"step":"CLASSIFICATION","provider":"anthropic","model":"claude-haiku-5-5"}

event: step
data: {"step":"EXTRACTION","documentType":"INVOICE","provider":"anthropic","model":"claude-opus-5-5"}

event: step
data: {"step":"VALIDATION"}

event: document
data: {"created":true,"location":"/api/documents/3f2b…","document":{"id":"3f2b…","status":"VALID",…}}
```

**Errores.** El flujo se abre justo antes de llamar al servicio. Lo que falla antes (400, 406, 413 y 415) pasa por el
advice como siempre. Lo que falla después, incluido un PDF rechazado, va en el evento `error`. El advice gana un método que
convierte una excepción en su Problem Details y lo usan las dos respuestas, para que no puedan divergir. El controlador
captura también los `Error` de Java, por ejemplo un `StackOverflowError` con un PDF malicioso.

No hay equivalente de `Retry-After`: `retryable` ya dice si merece la pena reintentar.

**Un solo final.** El JSON del evento final se genera entero antes de escribirlo. Si generarlo falla, se envía `error` en
su lugar. Un flujo que se corta sin evento final es un fallo de conexión, y el cliente tiene que tratarlo así.

## Decisión 5: desconexión, duración y parada

**Desconexión.** El servidor la nota al escribir: `ProgressStream` recibe una `IOException`, registra una línea INFO, deja
de escribir y no la propaga. El procesado sigue y el documento se guarda. **Comprobado:** ni Spring ni Tomcat registran
nada más. Si el cliente cierra de forma normal, la primera escritura puede tener éxito: el servidor se entera en una
posterior o no se entera. El resultado es el mismo.

**Cliente que no lee.** No frena el procesado: los `step` ocupan unos cientos de bytes y caben en los búferes del sistema. El
evento grande, `document`, se escribe después de guardar. Si esa escritura se bloquea, Tomcat la corta a los 60 s, que es su
valor por defecto, y se trata como una desconexión.

**Duración.** Sin límite propio. Con la configuración por defecto, cada llamada al LLM puede llegar a unos 15 minutos
(300 s por intento y 2 reintentos), hay dos por documento, y el OCR puede usar 60 s por página con un máximo de 50. Cada
parte ya tiene su límite; otro global solo cortaría trabajo pagado.

**Sin latido.** Haría falta otro hilo que escribiera en la misma respuesta. En local no hay intermediarios que corten una
conexión callada, y la subida actual ya está callada todo el tiempo. Se puede añadir después con comentarios SSE (`:`),
que los clientes ignoran.

**Parada.** Spring Boot deja de aceptar peticiones y espera hasta 30 s a las activas, que es su valor por defecto. Si no
terminan, la conexión se corta sin evento final y no se guarda nada a medias, porque el documento se escribe en una única
transacción al final.

## Riesgos

- **Volver a subir el PDF mientras el primer procesado sigue en marcha** repite las llamadas al LLM. Se guarda un solo
  documento y la segunda respuesta es un duplicado. Ya pasa hoy; el frontend lo reduce si no reintenta solo.
- **`docker compose stop` espera 10 s, no 30.** Parar la demo a mitad de un procesado puede perder una llamada pagada,
  como hoy.
- **Un proxy delante del backend** puede retener los eventos o cortar la conexión callada. Si el cambio del frontend pone
  nginx, tendrá que usar `proxy_buffering off` y subir `proxy_read_timeout`, también para la subida normal.
