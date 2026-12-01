## ADDED Requirements

### Requirement: Fallo del extractor
Si un extractor no puede producir el resultado, DEBE (MUST) lanzar `ExtractionFailedException` con un motivo no nulo
de `ExtractionFailureReason`, un mensaje no nulo ni en blanco y, si el proveedor devolvió un mensaje interpretable con
su uso de tokens (`usage`), sus metadatos; si no, metadatos vacíos. NO DEBE lanzar excepciones propias de un
proveedor. `ExtractionService` DEBE propagar la excepción sin cambiarla.

#### Scenario: Catálogo de motivos
- **DADO** (GIVEN) el catálogo `ExtractionFailureReason`
- **CUANDO** (WHEN) se enumeran sus valores
- **ENTONCES** (THEN) son exactamente, en este orden, `NOT_CONFIGURED`, `AUTHENTICATION_FAILED`, `REQUEST_REJECTED`, `RATE_LIMITED`, `PROVIDER_UNAVAILABLE`, `TIMEOUT`, `TRUNCATED`, `REFUSED`, `EMPTY_RESPONSE` e `INVALID_RESPONSE`
- **Y** `retryable()` es `true` solo para `RATE_LIMITED`, `PROVIDER_UNAVAILABLE` y `TIMEOUT`

#### Scenario: Motivo nulo o mensaje en blanco rechazados
- **DADO** (GIVEN) por separado un motivo `null` con el mensaje `"fallo"`, y el motivo `TIMEOUT` con el mensaje `"  "`
- **CUANDO** (WHEN) se intenta construir la excepción con cada par
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en ambos casos

#### Scenario: Metadatos opcionales del fallo
- **DADO** (GIVEN) los metadatos proveedor `"anthropic"`, modelo `"modelo-de-prueba"`, versión de prompt `"invoice/v1"`, tokens `1200` y `16000`, latencia `9000` ms y coste `0.3248`
- **CUANDO** (WHEN) se construye una excepción `TRUNCATED` con esos metadatos y otra `RATE_LIMITED` con metadatos `null`
- **ENTONCES** (THEN) la primera devuelve exactamente esos metadatos y la segunda devuelve metadatos vacíos

#### Scenario: Fallo propagado por el servicio
- **DADO** (GIVEN) un extractor falso configurado para lanzar `ExtractionFailedException` con motivo `TIMEOUT` y mensaje `"tiempo agotado"`
- **CUANDO** (WHEN) `ExtractionService` procesa una clasificación con candidatos `[INVOICE]` y el texto `{1: "FACTURA Nº F-2026/001"}`
- **ENTONCES** (THEN) el servicio lanza esa misma instancia de la excepción
- **Y** el extractor falso se ha invocado exactamente una vez

#### Scenario: Documento no soportado sin invocar al extractor que falla
- **DADO** (GIVEN) el mismo extractor falso configurado para fallar
- **CUANDO** (WHEN) `ExtractionService` procesa una clasificación con candidatos `[UNSUPPORTED]`
- **ENTONCES** (THEN) no se lanza ninguna excepción, la decisión es `Unsupported` y el extractor falso no se ha invocado

## MODIFIED Requirements

### Requirement: Independencia del proveedor de LLM
El contrato de extracción, la normalización y la validación NO DEBEN (MUST NOT) depender de ningún SDK de proveedor
de LLM ni de Jackson 2. Solo el adaptador de Claude (`com.docintel.extraction.adapter.claude..`) puede depender de
`com.anthropic..`, `com.fasterxml.jackson.core..` y `com.fasterxml.jackson.databind..`.

#### Scenario: Ninguna clase depende de un SDK de LLM
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con una regla de arquitectura
- **ENTONCES** (THEN) ninguna clase fuera de `com.docintel.extraction.adapter.claude..` depende de paquetes `com.anthropic..`

#### Scenario: Jackson 2 solo en el adaptador
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con una regla de arquitectura
- **ENTONCES** (THEN) ninguna clase fuera de `com.docintel.extraction.adapter.claude..` depende de `com.fasterxml.jackson.core..` ni de `com.fasterxml.jackson.databind..`

#### Scenario: Los tests no llaman a un LLM real
- **DADO** (GIVEN) las dependencias de Maven ya descargadas en el repositorio local y la variable `ANTHROPIC_API_KEY` sin definir
- **CUANDO** (WHEN) se ejecuta `./mvnw -o verify` desde `backend/`
- **ENTONCES** (THEN) el build termina en verde y todos los tests pasan usando solo el extractor falso o el servidor HTTP falso local del adaptador de Claude
