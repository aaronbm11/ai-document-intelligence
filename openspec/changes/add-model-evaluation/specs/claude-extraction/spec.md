## ADDED Requirements

### Requirement: Fábrica de extractores de Claude por modelo
`ClaudeDocumentExtractorFactory`, en `com.docintel.extraction.adapter.claude`, DEBE (MUST) implementar
`DocumentExtractorFactory` a partir de un `ClaudeProperties`. `forModel(model)` DEBE devolver un `ClaudeDocumentExtractor`
con una copia de esas propiedades en la que solo cambia `model`: clave, `base-url`, `max-tokens`, `effort`, `timeout`,
`max-retries`, versiones de prompt y precios son los mismos. Un modelo que no cumple el patrón de `model` DEBE fallar con un
error de argumento inválido.

#### Scenario: El mismo effort explícito para los tres modelos
- **DADO** (GIVEN) una `ClaudeDocumentExtractorFactory` con las propiedades del extractor de prueba y el servidor falso preparado con la respuesta correcta de factura
- **CUANDO** (WHEN) se extrae el tipo `INVOICE` con las páginas de la factura con `forModel("claude-haiku-5-5")`, con `forModel("claude-sonnet-5-5")` y con `forModel("claude-opus-5-5")`
- **ENTONCES** (THEN) el servidor recibe 3 peticiones, con `model` `"claude-haiku-5-5"`, `"claude-sonnet-5-5"` y `"claude-opus-5-5"`, en ese orden
- **Y** las tres tienen `output_config.effort` `"low"`, `max_tokens` `16000` y `system` igual al contenido de `prompts/invoice/v1.md`

#### Scenario: Effort configurado distinto
- **DADO** (GIVEN) una `ClaudeDocumentExtractorFactory` con las propiedades del extractor de prueba salvo `effort` `medium`
- **CUANDO** (WHEN) se extrae el tipo `INVOICE` con `forModel("claude-haiku-5-5")`
- **ENTONCES** (THEN) el cuerpo recibido tiene `output_config.effort` `"medium"` y `settings().effort()` es `"medium"`

#### Scenario: Modelo con formato no válido
- **DADO** (GIVEN) una `ClaudeDocumentExtractorFactory` con las propiedades del extractor de prueba
- **CUANDO** (WHEN) se llama a `forModel("Claude Opus")` y a `forModel(null)`
- **ENTONCES** (THEN) las dos llamadas fallan con un error de argumento inválido y el servidor falso no recibe ninguna petición

#### Scenario: Fábrica sin clave
- **DADO** (GIVEN) una `ClaudeDocumentExtractorFactory` con las propiedades del extractor de prueba pero con clave `null`
- **CUANDO** (WHEN) se consulta `settings()` y se extrae el tipo `INVOICE` con `forModel("claude-sonnet-5-5")`
- **ENTONCES** (THEN) `settings().configured()` es `false`
- **Y** la extracción falla con motivo `NOT_CONFIGURED` y el servidor falso no recibe ninguna petición

### Requirement: Instancias y cierre de la fábrica de Claude
Para un mismo modelo, `forModel` DEBE (MUST) devolver siempre la misma instancia, y `close()` DEBE cerrar todas las
instancias creadas. DEBE existir un bean `DocumentExtractorFactory` de tipo `ClaudeDocumentExtractorFactory`, que Spring
cierra al parar el contexto.

#### Scenario: Misma instancia por modelo y cierre
- **DADO** (GIVEN) una `ClaudeDocumentExtractorFactory` con las propiedades del extractor de prueba
- **CUANDO** (WHEN) se llama dos veces a `forModel("claude-sonnet-5-5")` y una a `forModel("claude-haiku-5-5")`, y después a `close()`
- **ENTONCES** (THEN) las dos primeras llamadas devuelven la misma instancia y la tercera, otra distinta
- **Y** tras `close()` se han cerrado las dos instancias creadas

#### Scenario: Bean de la fábrica
- **DADO** (GIVEN) un contexto de Spring sin ninguna propiedad `docintel.extraction.claude.*` ni clave
- **CUANDO** (WHEN) arranca
- **ENTONCES** (THEN) existe un bean `DocumentExtractorFactory` de tipo `ClaudeDocumentExtractorFactory`, que se cierra al parar el contexto
- **Y** el bean `DocumentExtractor` sigue siendo un `ClaudeDocumentExtractor` con `model` `"claude-opus-5-5"`

### Requirement: Ajustes y precios de la fábrica de Claude
`settings()` DEBE (MUST) devolver proveedor `anthropic`, `configured` igual a si hay clave, el `effort` tal como se envía a la
API, `max-tokens`, `max-retries`, `timeout`, las versiones de prompt y `promptsSha256`: el SHA-256 de los UTF-8 del prompt de
factura, el de albarán y los esquemas derivados de `INVOICE` y `DELIVERY_NOTE`, en ese orden y unidos con `\n`. `price(model)`
DEBE devolver los precios configurados del modelo, o vacío.

#### Scenario: Ajustes y precios
- **DADO** (GIVEN) una `ClaudeDocumentExtractorFactory` con las propiedades del extractor de prueba
- **CUANDO** (WHEN) se consultan `settings()`, `price("claude-haiku-5-5")` y `price("claude-nuevo-6")`
- **ENTONCES** (THEN) `settings()` tiene `provider` `"anthropic"`, `configured` `true`, `effort` `"low"`, `maxTokens` 16 000, `maxRetries` y `timeout` los de las propiedades de prueba y versiones de prompt `"v1"` y `"v1"`
- **Y** `promptsSha256` es el SHA-256 calculado en el test con `prompts/invoice/v1.md`, `prompts/delivery-note/v1.md` y los dos esquemas derivados
- **Y** el precio de `claude-haiku-5-5` es numéricamente `0.10` de entrada y `0.50` de salida
- **Y** el precio de `claude-nuevo-6` está vacío
