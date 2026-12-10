## ADDED Requirements

### Requirement: Fábrica de extractores por modelo
La API pública de `extraction` DEBE (MUST) ofrecer la interfaz `DocumentExtractorFactory`, que extiende `AutoCloseable`, con
`forModel(String model)` (un `DocumentExtractor` con la configuración del extractor por defecto salvo el modelo),
`settings()` (un `ExtractorSettings`) y `price(String model)` (un `Optional<TokenPrice>`). Ni la interfaz ni sus records
DEBEN depender de un SDK de LLM ni de `com.docintel.extraction.adapter..`.

#### Scenario: La fábrica no depende del proveedor
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) `DocumentExtractorFactory`, `ExtractorSettings` y `TokenPrice` están en el paquete `com.docintel.extraction` y no dependen de `com.anthropic..` ni de `com.docintel.extraction.adapter..`

### Requirement: Ajustes y precios de la fábrica
`ExtractorSettings` DEBE (MUST) ser un record con `provider`, `configured`, `effort`, `maxTokens`, `maxRetries`, `timeout`,
`invoicePromptVersion`, `deliveryNotePromptVersion` y `promptsSha256`: textos no en blanco, `maxTokens` mayor que 0,
`maxRetries` no negativo, `timeout` positivo y `promptsSha256` de 64 cifras hexadecimales en minúsculas. `TokenPrice` DEBE
ser un record con `inputPerMtok` y `outputPerMtok` (USD por millón de tokens, `BigDecimal`), obligatorios y no negativos.

#### Scenario: Componentes de los records
- **DADO** (GIVEN) los records `ExtractorSettings` y `TokenPrice` del paquete `com.docintel.extraction`
- **CUANDO** (WHEN) se consultan sus componentes
- **ENTONCES** (THEN) los de `ExtractorSettings` son exactamente `provider`, `configured`, `effort`, `maxTokens`, `maxRetries`, `timeout`, `invoicePromptVersion`, `deliveryNotePromptVersion` y `promptsSha256`, en ese orden
- **Y** los de `TokenPrice` son exactamente `inputPerMtok` y `outputPerMtok`

#### Scenario: Precio negativo o ausente rechazado
- **DADO** (GIVEN) por separado `TokenPrice(-0.01, 10)`, `TokenPrice(2, null)` y `TokenPrice(null, 10)`
- **CUANDO** (WHEN) se intenta construir cada uno
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en los tres casos

#### Scenario: Precio cero admitido
- **DADO** (GIVEN) `TokenPrice(0, 0)`
- **CUANDO** (WHEN) se construye
- **ENTONCES** (THEN) no falla y sus dos precios son numéricamente `0`

#### Scenario: Ajustes no válidos rechazados
- **DADO** (GIVEN) por separado un `ExtractorSettings` con `provider` `"  "`, con `effort` `null`, con `maxTokens` `0`, con `maxRetries` `-1`, con `timeout` `0s`, con `invoicePromptVersion` `""` y con `promptsSha256` `"abc"`, y el resto de valores `"anthropic"`, `true`, `"low"`, `16000`, `0`, `600s`, `"v1"`, `"v1"` y 64 ceros
- **CUANDO** (WHEN) se intenta construir cada uno
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en los siete casos
