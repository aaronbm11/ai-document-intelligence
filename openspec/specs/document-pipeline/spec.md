# document-pipeline Specification

## Purpose

Define la orquestación síncrona del flujo completo de un PDF: procesado del fichero, clasificación con un extracto,
enrutado, extracción, validación, tratamiento de los fallos del LLM y acumulación de metadatos y coste, en un servicio
del módulo `document` sin dependencias de Spring. En sus escenarios, «el pipeline de prueba» es `DocumentPipeline` con
un `PdfTextExtractor` real (configuración por defecto y un OCR falso que responde `UNAVAILABLE`), un clasificador
falso, un extractor falso y la configuración por defecto; «el PDF de la factura» es un PDF generado de 1 página con las
líneas de `fixtures/raw/invoice-f-2026-001.page1.txt`; «los metadatos de clasificación» son `anthropic`,
`claude-haiku-5-5`, `classification/v1`, tokens 1 000 y 50, latencia 800 ms y coste `0.000125`; y «los metadatos de
extracción» son `anthropic`, `claude-opus-5-5`, `invoice/v1`, tokens 1 200 y 350, latencia 2 300 ms y coste `0.0118`.

## Requirements

### Requirement: Flujo completo de un documento
`DocumentPipeline.process(byte[], fileName)` DEBE (MUST) procesar el PDF, clasificar un extracto, decidir el enrutado
con `ExtractionService`, extraer con el texto completo y validar con `InvoiceValidator` o `DeliveryNoteValidator`
según el tipo, también con el texto completo. Con `EXTRACT`, el resultado DEBE ser `Completed` con `EXTRACTED` y el
estado de la validación.

#### Scenario: Factura válida de principio a fin
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[INVOICE]` y motivo `"Contiene 'FACTURA Nº F-2026/001'"`, y un extractor falso con la fixture `invoice-f-2026-001`
- **CUANDO** (WHEN) se procesa el PDF de la factura con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) el resultado es `Completed` con resultado `EXTRACTED`, estado `VALID`, una extracción de factura con `total.value` `181.50` y una validación `VALID` sin hallazgos
- **Y** el clasificador falso y el extractor falso registran 1 invocación cada uno; el extractor con tipo `INVOICE` y el mismo texto por página que produjo el procesado

#### Scenario: Factura con total incoherente
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[INVOICE]` y un extractor falso con la fixture `invoice-f-2026-001` cambiada a `total` `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el resultado es `Completed` con resultado `EXTRACTED` y estado `NEEDS_REVIEW`
- **Y** la validación tiene un único hallazgo, `TOTAL_INCOHERENTE` en `total`

#### Scenario: Albarán validado con su validador
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[DELIVERY_NOTE]`, un extractor falso con la fixture `delivery-note-alb-0457` y un PDF generado de 1 página con las líneas de `fixtures/raw/delivery-note-alb-0457.page1.txt`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Completed` con resultado `EXTRACTED`, una extracción de albarán con `number.value` `"ALB-0457"` y la validación que da `DeliveryNoteValidator` con el mismo texto por página
- **Y** el extractor falso registra 1 invocación con tipo `DELIVERY_NOTE`

#### Scenario: Cita en una página fuera del extracto
- **DADO** (GIVEN) el pipeline de prueba, un PDF generado de 3 páginas con `"FACTURA Nº F-2026/001"`, `"Detalle de líneas"` y `"TOTAL 181,50"`, un clasificador falso que devuelve `[INVOICE]` y un extractor falso con la fixture `invoice-f-2026-001` cambiada a `total` `{ value: "181,50", page: 3, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el clasificador falso recibe solo las páginas `1` y `2`
- **Y** la validación no tiene ningún hallazgo `SIN_RESPALDO` en `total`

### Requirement: PDF rechazado sin llamar al LLM
Si el procesado devuelve `Rejected`, el pipeline DEBE (MUST) devolver `Rejected` con el mismo código y mensaje, y NO
DEBE invocar al clasificador ni al extractor.

#### Scenario: Fichero que no es PDF
- **DADO** (GIVEN) el pipeline de prueba
- **CUANDO** (WHEN) se procesan los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00` con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) el resultado es `Rejected` con código `NOT_A_PDF` y el mensaje no vacío del procesado
- **Y** el clasificador falso y el extractor falso registran 0 invocaciones

#### Scenario: PDF cifrado
- **DADO** (GIVEN) el pipeline de prueba y un PDF generado de 1 página cifrado con contraseña de usuario `"secreta"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Rejected` con código `ENCRYPTED` y el clasificador falso registra 0 invocaciones

### Requirement: Documento sin texto sin llamar al LLM
Si el documento procesado tiene el aviso `NO_TEXT_IN_DOCUMENT`, el pipeline NO DEBE (MUST NOT) invocar al clasificador
ni al extractor, y DEBE devolver `Completed` con resultado `NO_TEXT`, estado `NEEDS_REVIEW`, sin clasificación,
extracción ni validación, con los avisos del procesado y sin llamadas al LLM.

#### Scenario: Dos páginas en blanco
- **DADO** (GIVEN) el pipeline de prueba y un PDF generado de 2 páginas en blanco
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Completed` con resultado `NO_TEXT`, estado `NEEDS_REVIEW` y sin clasificación, extracción ni validación
- **Y** los avisos del procesado son, en orden, `OCR_UNAVAILABLE` (página 1), `OCR_UNAVAILABLE` (página 2) y `NO_TEXT_IN_DOCUMENT`
- **Y** el uso del LLM no tiene llamadas, los totales de tokens y latencia son 0 y el coste total es numéricamente `0`
- **Y** el clasificador falso y el extractor falso registran 0 invocaciones

### Requirement: Extracto para la clasificación
El clasificador DEBE (MUST) recibir las primeras `max-pages` páginas con origen `NATIVE` u `OCR`, con su número real y
en orden, cada una cortada a `max-chars-per-page` unidades UTF-16 sin partir un par sustituto. La extracción y la
validación DEBEN recibir el texto completo.

#### Scenario: Primera página vacía
- **DADO** (GIVEN) el pipeline de prueba y un PDF generado de 4 páginas: la 1 en blanco y la 2, 3 y 4 con `"FACTURA Nº F-2026/001"`, `"Detalle de líneas"` y `"TOTAL 181,50"`; y un clasificador falso que devuelve `[INVOICE]`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el clasificador falso recibe un texto por página con exactamente las claves `2` y `3`, en ese orden
- **Y** el extractor falso recibe las 4 páginas

#### Scenario: Página larga recortada
- **DADO** (GIVEN) un texto por página `{1: <4 001 caracteres "A">}` con origen `NATIVE` y la configuración por defecto
- **CUANDO** (WHEN) se construye el extracto
- **ENTONCES** (THEN) la página 1 del extracto tiene exactamente 4 000 caracteres `"A"`

#### Scenario: Corte sin partir un par sustituto
- **DADO** (GIVEN) un texto por página `{1: <3 999 caracteres "A"> + "😀" + "B">}` con origen `NATIVE` y la configuración por defecto
- **CUANDO** (WHEN) se construye el extracto
- **ENTONCES** (THEN) la página 1 del extracto es exactamente los 3 999 caracteres `"A"`

#### Scenario: Página exactamente en el límite
- **DADO** (GIVEN) un texto por página `{1: <4 000 caracteres "A">}` con origen `NATIVE` y la configuración por defecto
- **CUANDO** (WHEN) se construye el extracto
- **ENTONCES** (THEN) la página 1 del extracto es igual al texto original

### Requirement: Configuración del extracto
`docintel.document.classification-excerpt` DEBE (MUST) tener por defecto `max-pages` 2 y `max-chars-per-page` 4000.
Construir la configuración DEBE fallar con un error de argumento inválido si `max-pages` está fuera de 1–50 o
`max-chars-per-page` fuera de 500–100000.

#### Scenario: Valores por defecto del extracto
- **DADO** (GIVEN) un contexto de Spring sin ninguna propiedad `docintel.document.*`
- **CUANDO** (WHEN) arranca
- **ENTONCES** (THEN) `DocumentPipelineProperties` tiene `excerptMaxPages` 2 y `excerptMaxCharsPerPage` 4 000
- **Y** existe un bean `DocumentPipeline`

#### Scenario: Límites del extracto
- **DADO** (GIVEN) por separado los valores válidos `max-pages` `1` y `50` y `max-chars-per-page` `500` y `100000`, y los no válidos `max-pages` `0` y `51` y `max-chars-per-page` `499` y `100001`
- **CUANDO** (WHEN) se construye `DocumentPipelineProperties` sin Spring con cada valor y el resto por defecto
- **ENTONCES** (THEN) los válidos se construyen y conservan el valor, y los no válidos fallan con un error de argumento inválido

#### Scenario: Valor del extracto no válido con Spring
- **DADO** (GIVEN) la propiedad `docintel.document.classification-excerpt.max-pages=0`
- **CUANDO** (WHEN) arranca el contexto
- **ENTONCES** (THEN) el contexto no arranca y la causa es un error de argumento inválido

### Requirement: Documentos no soportados y ambiguos
Con la decisión `UNSUPPORTED`, el pipeline DEBE (MUST) devolver `Completed` con resultado `UNSUPPORTED` y estado
`UNSUPPORTED`; con `NEEDS_REVIEW`, resultado `AMBIGUOUS` y estado `NEEDS_REVIEW`. En ambos casos conserva la
clasificación y NO DEBE invocar al extractor.

#### Scenario: Contrato no soportado
- **DADO** (GIVEN) el pipeline de prueba, un PDF generado de 1 página con `"CONTRATO DE ARRENDAMIENTO DE LOCAL"` y un clasificador falso que devuelve `[UNSUPPORTED]` y motivo `"Contrato de arrendamiento, no es factura ni albarán"`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Completed` con resultado `UNSUPPORTED`, estado `UNSUPPORTED`, la clasificación `[UNSUPPORTED]` con ese motivo y sin extracción ni validación
- **Y** el extractor falso registra 0 invocaciones

#### Scenario: Albarán-factura ambiguo
- **DADO** (GIVEN) el pipeline de prueba, un PDF generado de 1 página con `"ALBARÁN-FACTURA Nº 77"` y un clasificador falso que devuelve `[INVOICE, DELIVERY_NOTE]`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) el resultado es `Completed` con resultado `AMBIGUOUS`, estado `NEEDS_REVIEW` y la clasificación `[INVOICE, DELIVERY_NOTE]`
- **Y** el extractor falso registra 0 invocaciones

### Requirement: Invariantes del resultado completado
Un `Completed` DEBE (MUST) cumplir: `EXTRACTED` ⇔ hay extracción y validación, con el estado de la validación y una
clasificación de un único candidato `INVOICE` o `DELIVERY_NOTE` igual a `extraction.type()`; `UNSUPPORTED` exige
`[UNSUPPORTED]` y estado `UNSUPPORTED`; `AMBIGUOUS`, clasificación ambigua y `NEEDS_REVIEW`; `NO_TEXT`, `NEEDS_REVIEW`
sin clasificación ni llamadas. Otra combinación DEBE fallar.

#### Scenario: Combinaciones no válidas
- **DADO** (GIVEN) por separado: resultado `EXTRACTED` sin extracción; resultado `UNSUPPORTED` con estado `VALID`; resultado `NO_TEXT` con una clasificación `[INVOICE]`; resultado `EXTRACTED` con estado `VALID` y una validación `NEEDS_REVIEW`; resultado `EXTRACTED` con clasificación `[INVOICE]` y una extracción de albarán; y resultado `EXTRACTED` con clasificación `[UNSUPPORTED]`
- **CUANDO** (WHEN) se intenta construir `Completed` con cada combinación
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en todos los casos

### Requirement: Fallos del LLM en el pipeline
Si el clasificador o el extractor lanzan `ExtractionFailedException`, el pipeline DEBE (MUST) devolver `Failed` con la
etapa (`CLASSIFICATION` o `EXTRACTION`), el motivo, su mensaje y las llamadas acumuladas, incluida la fallida si trae
metadatos. Tras un fallo de clasificación NO DEBE invocar al extractor. Otras excepciones DEBEN propagarse sin cambios.

#### Scenario: Clasificador no configurado
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que lanza `ExtractionFailedException` con motivo `NOT_CONFIGURED` y mensaje `"falta ANTHROPIC_API_KEY"`
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el resultado es `Failed` con etapa `CLASSIFICATION`, motivo `NOT_CONFIGURED` y sin llamadas
- **Y** el extractor falso registra 0 invocaciones

#### Scenario: Límite de peticiones al clasificar
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que lanza `ExtractionFailedException` con motivo `RATE_LIMITED` sin metadatos
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el resultado es `Failed` con etapa `CLASSIFICATION`, motivo `RATE_LIMITED` y `reason().retryable()` `true`

#### Scenario: Tiempo agotado al extraer
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[INVOICE]` con los metadatos de clasificación y un extractor falso que lanza `ExtractionFailedException` con motivo `TIMEOUT` sin metadatos
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el resultado es `Failed` con etapa `EXTRACTION` y motivo `TIMEOUT`
- **Y** el uso del LLM tiene una única llamada, `CLASSIFICATION`, con los metadatos de clasificación, y coste total `0.000125`

#### Scenario: Salida truncada con metadatos
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[INVOICE]` con los metadatos de clasificación y un extractor falso que lanza `TRUNCATED` con metadatos `anthropic`, `claude-opus-5-5`, `invoice/v1`, tokens 1 200 y 16 000, latencia 9 000 ms y coste `0.3248`
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el resultado es `Failed` con etapa `EXTRACTION` y motivo `TRUNCATED`
- **Y** el uso tiene 2 llamadas, `CLASSIFICATION` y `EXTRACTION`, con tokens totales 2 200 y 16 050 y coste total numéricamente `0.324925`

#### Scenario: Excepción inesperada propagada
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que lanza `IllegalStateException("fallo interno")`
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el pipeline lanza esa misma instancia de `IllegalStateException`

### Requirement: Metadatos acumulados
El resultado DEBE (MUST) llevar el uso del LLM: una llamada por cada clasificación o extracción con metadatos, en
orden y con su etapa, y los totales de tokens, latencia y coste. El coste total DEBE ser `null` si alguna llamada no
tiene coste, y `0` sin llamadas. `Completed` DEBE incluir el documento procesado con sus metadatos y avisos.

#### Scenario: Clasificación y extracción sumadas
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[INVOICE]` con los metadatos de clasificación y un extractor falso con la fixture `invoice-f-2026-001` y los metadatos de extracción
- **CUANDO** (WHEN) se procesa el PDF de la factura con el nombre `"factura.pdf"`
- **ENTONCES** (THEN) el uso tiene, en orden, una llamada `CLASSIFICATION` y una `EXTRACTION` con esos metadatos
- **Y** los totales son tokens de entrada 2 200, de salida 400, latencia 3 100 ms y coste numéricamente igual a `0.011925`
- **Y** el documento procesado tiene `fileName` `"factura.pdf"`, `pageCount` 1 y la página 1 con origen `NATIVE`

#### Scenario: Una llamada sin precio
- **DADO** (GIVEN) el pipeline de prueba con los metadatos de clasificación salvo coste `null` y el extractor con los metadatos de extracción
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el coste total es `null` y los tokens totales son 2 200 y 400

#### Scenario: Llamadas sin metadatos
- **DADO** (GIVEN) el pipeline de prueba con un clasificador falso que devuelve `[INVOICE]` sin metadatos y un extractor falso con la fixture `invoice-f-2026-001` sin metadatos
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) el uso no tiene llamadas y el coste total es numéricamente `0`

### Requirement: Registro del pipeline sin datos del documento
El pipeline DEBE (MUST) registrar una línea por documento con resultado, estado, tipo, páginas, códigos de aviso,
tokens, latencias y coste totales, o con la etapa y el motivo si falla, o con el código si se rechaza. NO DEBE
registrar el texto de las páginas, citas, valores extraídos, el motivo de la clasificación, el nombre del fichero ni
trazas.

#### Scenario: Log de una factura completada
- **DADO** (GIVEN) el pipeline de prueba del escenario «Clasificación y extracción sumadas» y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se procesa el PDF de la factura con el nombre `"factura-cliente-secreto.pdf"`
- **ENTONCES** (THEN) la salida capturada contiene `"EXTRACTED"`, `"VALID"` y `"0.011925"`
- **Y** no contiene `"F-2026/001"`, `"Suministros Levante SL"`, `"Contiene '"`, `"Base imponible"` ni `"factura-cliente-secreto"`

#### Scenario: Log de un rechazo
- **DADO** (GIVEN) el pipeline de prueba y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se procesan los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00` con el nombre `"factura-cliente-secreto.pdf"`
- **ENTONCES** (THEN) la salida capturada contiene `"NOT_A_PDF"`
- **Y** no contiene `"factura-cliente-secreto"`

#### Scenario: Log de un fallo
- **DADO** (GIVEN) el pipeline de prueba del escenario «Tiempo agotado al extraer» y la captura de la salida estándar y de errores
- **CUANDO** (WHEN) se procesa el PDF de la factura
- **ENTONCES** (THEN) la salida capturada contiene `"EXTRACTION"` y `"TIMEOUT"` y no contiene `"F-2026/001"` ni `"\tat "`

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
