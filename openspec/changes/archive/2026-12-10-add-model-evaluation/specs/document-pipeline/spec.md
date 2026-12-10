## MODIFIED Requirements

### Requirement: Independencia del módulo document
Ningún módulo salvo `evaluation` DEBE (MUST) depender de `com.docintel.document..`, y `evaluation` solo de los tipos del
pipeline del paquete `com.docintel.document` que lista `model-evaluation`. El paquete `com.docintel.document` NO DEBE
depender de Spring, `jakarta`, Jackson, `com.anthropic` ni `com.docintel.evaluation..`. Solo `com.docintel.document.api..` puede depender de Spring Web o
`jakarta.servlet`, y `document` NO DEBE depender de `com.docintel.extraction.adapter..`.

#### Scenario: Reglas de arquitectura de document
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) ninguna clase de `processing`, `extraction`, `validation` ni `review` depende de `com.docintel.document..`
- **Y** las clases de `evaluation` solo dependen, dentro de `com.docintel.document..`, de `DocumentPipeline`, `DocumentPipelineProperties`, `PipelineResult` (y sus records anidados), `PipelineStage`, `PipelineOutcome`, `DocumentStatus`, `LlmUsage`, `LlmCall`, `ProgressListener` y `ProcessingStep` (y sus records anidados)
- **Y** ninguna clase del paquete `com.docintel.document` depende de `org.springframework..`, `jakarta..`, `tools.jackson..`, `com.fasterxml.jackson..`, `com.anthropic..` ni `com.docintel.evaluation..`
- **Y** ninguna clase fuera de `com.docintel.document.api..` depende de `org.springframework.web..` ni de `jakarta.servlet..`
- **Y** ninguna clase de `com.docintel.document..` depende de `com.docintel.extraction.adapter..`

#### Scenario: La evaluación usa el pipeline sin tocar la persistencia
- **DADO** (GIVEN) una clase de prueba importada en el análisis de arquitectura, en el paquete `com.docintel.evaluation`, que usa `com.docintel.document.persistence.DocumentWriter`, y otra que usa `com.docintel.document.DocumentService`
- **CUANDO** (WHEN) se comprueba la regla de `evaluation` sobre `document`
- **ENTONCES** (THEN) la regla falla con las dos y nombra cada clase
- **Y** la misma comprobación sobre una clase de prueba de `com.docintel.evaluation` que solo usa `com.docintel.document.DocumentPipeline` pasa
