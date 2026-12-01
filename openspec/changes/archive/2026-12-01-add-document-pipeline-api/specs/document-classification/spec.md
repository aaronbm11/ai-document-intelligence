## ADDED Requirements

### Requirement: Contrato del clasificador de documentos
El puerto `DocumentClassifier` DEBE (MUST) recibir el texto por página (mapa no vacío de página ≥ 1 a texto no nulo)
y devolver un `ClassifierOutput` con la `ClassificationResult` y metadatos opcionales (`ExtractionMetadata`). Antes
de producir nada DEBE aplicar `checkRequest`. Si no puede clasificar, DEBE lanzar `ExtractionFailedException` y NO
DEBE lanzar excepciones propias de un proveedor.

#### Scenario: Clasificación con el clasificador falso
- **DADO** (GIVEN) un clasificador falso configurado con candidatos `[INVOICE]` y motivo `"Contiene 'FACTURA Nº F-2026/001'"`, sin metadatos
- **CUANDO** (WHEN) se clasifica el texto `{1: "FACTURA Nº F-2026/001"}`
- **ENTONCES** (THEN) la salida tiene una clasificación con tipo resuelto `INVOICE` y no tiene metadatos
- **Y** el clasificador falso registra 1 invocación con el texto `{1: "FACTURA Nº F-2026/001"}`

#### Scenario: Metadatos de la clasificación
- **DADO** (GIVEN) un clasificador falso configurado con candidatos `[DELIVERY_NOTE]` y los metadatos proveedor `"anthropic"`, modelo `"claude-haiku-5-5"`, versión de prompt `"classification/v1"`, tokens `1000` y `50`, latencia `800` ms y coste `0.000125`
- **CUANDO** (WHEN) se clasifica el texto `{1: "ALBARÁN ALB-0457"}`
- **ENTONCES** (THEN) la salida devuelve exactamente esos metadatos

#### Scenario: Texto por página vacío rechazado
- **DADO** (GIVEN) el comprobador `DocumentClassifier.checkRequest`
- **CUANDO** (WHEN) se comprueba por separado `{}`, `null`, `{0: "FACTURA"}` y `{1: null}`
- **ENTONCES** (THEN) la comprobación falla con un error de argumento inválido en los cuatro casos

#### Scenario: Salida sin clasificación rechazada
- **DADO** (GIVEN) una clasificación `null` y metadatos vacíos
- **CUANDO** (WHEN) se intenta crear un `ClassifierOutput`
- **ENTONCES** (THEN) la creación falla con un error de argumento inválido

#### Scenario: Fallo del clasificador
- **DADO** (GIVEN) un clasificador falso configurado para lanzar `ExtractionFailedException` con motivo `RATE_LIMITED` y mensaje `"límite de peticiones"`
- **CUANDO** (WHEN) se clasifica el texto `{1: "FACTURA Nº F-2026/001"}`
- **ENTONCES** (THEN) se lanza esa misma instancia de la excepción, con motivo `RATE_LIMITED` y `retryable()` `true`
