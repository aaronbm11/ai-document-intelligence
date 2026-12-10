# model-evaluation Specification

## Purpose

Define el ejecutor manual que lleva el dataset de evaluación por el pipeline real con varios modelos de extracción: cómo se
lanza sin tocar la demo ni el build, el plan sin gasto, la estimación y el tope del coste, la piloto, el registro y la
reanudación, la comparación de campos, las métricas por modelo y el informe. En sus escenarios, «el ejecutor de prueba» es
`EvaluationRunner` con un `PdfTextExtractor` real (configuración por defecto y un OCR falso que responde `UNAVAILABLE`), un
clasificador falso de modelo `claude-haiku-5-5` que devuelve el tipo esperado del documento con «los metadatos de
clasificación» (1 100 y 100 tokens, 900 ms, coste `0.00016`), y una fábrica falsa con ajustes
`provider` `"anthropic"`, `configured` `true`, `effort` `"low"`, `maxTokens` 16 000, `maxRetries` 0, `timeout` 600 s,
versiones de prompt `"v1"` y `promptsSha256` de 64 ceros, y los precios por defecto, cuyos extractores devuelven la `extraction` de la
etiqueta con 3 000 tokens de entrada y 1 200 de salida, latencia de 2 000 ms con `claude-haiku-5-5`, 4 000 ms con
`claude-sonnet-5-5` y 8 000 ms con `claude-opus-5-5`, y coste según el precio del modelo (`0.0009`, `0.018` y `0.036`); «el
dataset de prueba» es una copia en una carpeta temporal con solo `inv-02`, `dn-01` y `uns-01` (piloto `inv-02` y `dn-01`) y
el manifiesto ajustado; y «la carpeta de la ejecución» es `<salida temporal>/<id>/`.

## Requirements

### Requirement: Lanzamiento manual
La evaluación DEBE (MUST) lanzarse solo a mano, desde `backend/`, con
`./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="<argumentos>"`. El `pom.xml` DEBE fijar la propiedad `start-class`
en `com.docintel.BackendApplication`, y el perfil `eval` solo DEBE cambiarla a
`com.docintel.evaluation.app.EvaluationApplication`, así que el jar de la demo no cambia. Ningún test DEBE lanzar una
evaluación con el LLM real.

#### Scenario: Perfil de Maven de la evaluación
- **DADO** (GIVEN) `backend/pom.xml`
- **CUANDO** (WHEN) lo lee un test JUnit
- **ENTONCES** (THEN) sus propiedades tienen `start-class` `com.docintel.BackendApplication`
- **Y** el perfil `eval` solo define la propiedad `start-class` con el valor `com.docintel.evaluation.app.EvaluationApplication`

#### Scenario: El jar de la demo no cambia de clase principal
- **DADO** (GIVEN) el código con `EvaluationApplication`
- **CUANDO** (WHEN) se ejecuta `./mvnw -o package -DskipTests` desde `backend/`
- **ENTONCES** (THEN) el build termina en verde y el `MANIFEST.MF` del jar tiene `Start-Class` `com.docintel.BackendApplication`

### Requirement: Contexto aislado de la demo
`EvaluationApplication` NO DEBE (MUST NOT) usar autoconfiguración: arranca sin servidor web, con el perfil de Spring
`evaluation`, y escanea solo `com.docintel.processing.config`, `com.docintel.extraction.adapter.claude.config` y
`com.docintel.evaluation.app`, así que no crea `DataSource`, no ejecuta Flyway y no abre puertos. Todas las clases de
`com.docintel.evaluation.app` DEBEN llevar `@Profile("evaluation")`, para que la demo no las cargue.

#### Scenario: Contexto de la evaluación sin base de datos ni servidor web
- **DADO** (GIVEN) `EvaluationApplication` con `docintel.extraction.claude.base-url` apuntando al servidor HTTP falso local, la clave `sk-ant-test-0000`, `spring.datasource.url=jdbc:postgresql://127.0.0.1:1/nada`, el dataset de prueba y una carpeta de salida temporal
- **CUANDO** (WHEN) arranca con los argumentos `--run=prueba --phase=pilot --dataset=<copia del dataset de prueba> --out=<salida temporal>`
- **ENTONCES** (THEN) termina con código de salida 0
- **Y** el contexto no tiene ningún bean de tipo `javax.sql.DataSource` y no es un `WebServerApplicationContext`
- **Y** el servidor falso no ha recibido ninguna petición

#### Scenario: La demo no carga la evaluación
- **DADO** (GIVEN) el contexto completo de la aplicación de la demo, con PostgreSQL de Testcontainers
- **CUANDO** (WHEN) arranca
- **ENTONCES** (THEN) no tiene ningún bean cuya clase esté en `com.docintel.evaluation..`

### Requirement: Llamadas sin reintentos en la evaluación
`application-evaluation.properties` DEBE (MUST) fijar `docintel.extraction.claude.max-retries=0` y
`docintel.extraction.claude.timeout=600s`, para que cada llamada pagada quede registrada una sola vez y una salida de 16 000
tokens de Opus quepa en el tiempo. El ejecutor DEBE terminar con `REFUSED` si `settings().maxRetries()` no es 0.

#### Scenario: Reintentos desactivados y tiempo máximo en la evaluación
- **DADO** (GIVEN) `EvaluationApplication` con `base-url` apuntando al servidor HTTP falso local y sin ninguna otra propiedad `docintel.extraction.claude.*`
- **CUANDO** (WHEN) arranca el contexto
- **ENTONCES** (THEN) `settings()` del bean `DocumentExtractorFactory` tiene `maxRetries` 0 y `timeout` 600 segundos
- **Y** `application-evaluation.properties` define exactamente `docintel.extraction.claude.max-retries=0` y `docintel.extraction.claude.timeout=600s`

#### Scenario: Reintentos del SDK activados
- **DADO** (GIVEN) el ejecutor de prueba con la fábrica falsa con `maxRetries` 2
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED`, el mensaje contiene `"max-retries"` y no hay invocaciones de `classify` ni de `extract`

### Requirement: Argumentos de la orden
`EvaluationCommand.parse` (`com.docintel.evaluation`) DEBE (MUST) aceptar `--run=<id>` (obligatorio, con el patrón
`^[a-z0-9][a-z0-9-]{0,63}$`), `--phase=<pilot|full|report>` (obligatorio), `--confirm-spend` (sin valor),
`--max-usd=<decimal>` (por defecto `4.00`, mayor que 0 y como mucho `4.50`), `--dataset=<carpeta>` (por defecto
`../evaluation/dataset/v1`) y `--out=<carpeta>` (por defecto `../docs/evaluacion`).

#### Scenario: Valores por defecto
- **DADO** (GIVEN) los argumentos `--run=2026-12-10 --phase=pilot`
- **CUANDO** (WHEN) se interpretan
- **ENTONCES** (THEN) la fase es `PILOT`, la confirmación es `false`, el tope es numéricamente `4.00`, el dataset es `../evaluation/dataset/v1` y la salida es `../docs/evaluacion`

#### Scenario: Valores límite del tope
- **DADO** (GIVEN) por separado `--max-usd=4.50` y `--max-usd=0.01`, con `--run=r1 --phase=full`
- **CUANDO** (WHEN) se interpretan
- **ENTONCES** (THEN) los dos se aceptan y conservan su valor

### Requirement: Argumentos rechazados
Un argumento desconocido, la falta de uno obligatorio, un valor no válido, `--confirm-spend` con valor o `--confirm-spend` con
`--phase=report` DEBEN (MUST) fallar con un error de argumento inválido que nombre el argumento, sin llamar al LLM. La
aplicación DEBE traducirlo al código de salida 2.

#### Scenario: Argumentos no válidos
- **DADO** (GIVEN) por separado: sin `--run`; `--run=../x`; `--run=Run1`; sin `--phase`; `--phase=todo`; `--max-usd=4.51`; `--max-usd=0`; `--max-usd=abc`; `--confirm-spend=true`; `--phase=report --confirm-spend`; y `--modelo=opus`, con el resto válido
- **CUANDO** (WHEN) se interpretan
- **ENTONCES** (THEN) todos fallan con un error de argumento inválido cuyo mensaje nombra el argumento afectado

### Requirement: Plan sin confirmación
Con `--phase=pilot` o `--phase=full` sin `--confirm-spend`, el ejecutor DEBE (MUST) cargar el dataset, procesar cada PDF con
`PdfTextExtractor` y mostrar el plan: por modelo, pendientes y coste esperado y de peor caso; y el gasto acumulado de todas las
ejecuciones, el tope, si hay clave, los escaneados sin origen `OCR` y la orden para confirmar. NO DEBE llamar al LLM ni
escribir ficheros, y termina con `PLANNED`.

#### Scenario: Plan de la piloto
- **DADO** (GIVEN) el ejecutor de prueba, el dataset de prueba y una carpeta de salida que no existe
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot`
- **ENTONCES** (THEN) el estado es `PLANNED` y el plan tiene, para cada uno de los 3 modelos, 2 documentos pendientes y un coste esperado y de peor caso mayores que 0
- **Y** el gasto acumulado del plan es numéricamente `0`, el tope `4.00` y la orden de confirmación contiene `--run=r1 --phase=pilot --confirm-spend`
- **Y** el clasificador falso y la fábrica falsa registran 0 invocaciones de `classify`, `forModel` y `extract`
- **Y** la carpeta de salida sigue sin existir

#### Scenario: Plan sin clave
- **DADO** (GIVEN) el ejecutor de prueba con la fábrica falsa con `configured` `false`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=full`
- **ENTONCES** (THEN) el estado es `PLANNED` y el plan indica que la clave no está configurada

### Requirement: Comprobaciones antes de gastar
Con `--confirm-spend`, antes de la primera llamada, el ejecutor DEBE (MUST) terminar con `REFUSED` (código de salida 2), sin
llamar al LLM ni escribir ficheros, si: no hay clave (mensaje con `"ANTHROPIC_API_KEY"`); un modelo de extracción o el del
clasificador no tiene precio, o el clasificador no informa de su modelo; o una página de un escaneado no tiene origen `OCR`.
El mensaje DEBE nombrar la causa.

#### Scenario: Sin clave
- **DADO** (GIVEN) el ejecutor de prueba con la fábrica falsa con `configured` `false`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED`, el mensaje contiene `"ANTHROPIC_API_KEY"` y la carpeta de la ejecución no existe

#### Scenario: Modelo sin precio
- **DADO** (GIVEN) el ejecutor de prueba con la fábrica falsa sin precio para `claude-sonnet-5-5`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED`, el mensaje contiene `"claude-sonnet-5-5"` y no hay invocaciones de `classify` ni de `extract`

#### Scenario: Escaneado sin OCR
- **DADO** (GIVEN) el ejecutor de prueba y una copia del dataset de prueba a la que se añade `inv-10`, con el OCR falso que responde `UNAVAILABLE`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=full --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED` y el mensaje contiene `"inv-10"` y `"OCR"`

### Requirement: Estado previo coherente
Con `--confirm-spend`, el ejecutor DEBE (MUST) terminar también con `REFUSED`, sin llamar al LLM, si el dataset no se puede
cargar, si `run.json` tiene otra huella, si un `attempts.jsonl` de la carpeta de salida tiene una línea ilegible que no es la
última, o si la fase es `full` y algún par de la piloto no tiene un intento definitivo `COMPLETED`. El mensaje DEBE nombrar
la causa.

#### Scenario: Pasada completa sin piloto terminada
- **DADO** (GIVEN) el ejecutor de prueba y una carpeta de la ejecución con intentos definitivos de `inv-02` para los 3 modelos y de `dn-01` solo para `claude-haiku-5-5`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=full --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED`, el mensaje contiene `"piloto"` y no hay invocaciones de `classify` ni de `extract`

#### Scenario: Piloto con un fallo definitivo
- **DADO** (GIVEN) una carpeta de la ejecución con los 6 intentos definitivos de la piloto, uno de ellos `FAILED` con motivo `TRUNCATED`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=full --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED`, el mensaje contiene `"piloto"` y no hay invocaciones de `classify` ni de `extract`

#### Scenario: Huella distinta al reanudar
- **DADO** (GIVEN) una carpeta de la ejecución creada por una piloto del ejecutor de prueba, y la fábrica falsa cambiada a `invoicePromptVersion` `"v2"`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=full --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED`, el mensaje contiene `"invoicePromptVersion"` y `attempts.jsonl` no cambia

#### Scenario: Línea dañada en otra ejecución
- **DADO** (GIVEN) una carpeta de salida con otra ejecución, `r0`, cuyo `attempts.jsonl` tiene la línea `no es json` en medio
- **CUANDO** (WHEN) el ejecutor de prueba se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `REFUSED` y el mensaje contiene `"r0"`

### Requirement: Pipeline real con un extractor por modelo
Con `--confirm-spend`, el ejecutor DEBE (MUST) llevar cada par (documento, modelo) pendiente por un `DocumentPipeline` con el
`PdfTextExtractor` y el `DocumentClassifier` del contexto, `DocumentPipelineProperties.defaults()` y `factory.forModel(modelo)`,
en el orden del manifiesto y, en cada documento, con `claude-haiku-5-5`, `claude-sonnet-5-5` y `claude-opus-5-5`. Un par es
pendiente si no tiene intento definitivo. La fase `pilot` solo incluye los documentos piloto.

#### Scenario: Piloto completa
- **DADO** (GIVEN) el ejecutor de prueba, el dataset de prueba y una carpeta de salida vacía
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `COMPLETED` y los extractores se han invocado 6 veces, en este orden: `inv-02` con Haiku, Sonnet y Opus, y `dn-01` con Haiku, Sonnet y Opus
- **Y** cada extractor recibe el texto por página completo que da `PdfTextExtractor` para ese PDF
- **Y** hay 6 intentos definitivos, todos `COMPLETED` con resultado `EXTRACTED` y estado `VALID`
- **Y** el gasto acumulado es numéricamente `0.11076`

#### Scenario: Pasada completa tras la piloto
- **DADO** (GIVEN) la carpeta de la ejecución del escenario «Piloto completa»
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=full --confirm-spend`
- **ENTONCES** (THEN) el estado es `COMPLETED`, el clasificador se invoca 3 veces (solo con `uns-01`) y ningún extractor se invoca
- **Y** hay 9 intentos definitivos y los 3 de `uns-01` tienen resultado `UNSUPPORTED`
- **Y** el gasto acumulado es numéricamente `0.11124`

### Requirement: Ajustes iguales para los tres modelos
El ejecutor DEBE (MUST) crear todos los extractores con la misma fábrica, así que los tres modelos usan los mismos ajustes. En
la primera ejecución confirmada DEBE escribir `run.json` con la huella: versión y SHA-256 del manifiesto, modelos en orden,
modelo del clasificador y, de `settings()`, proveedor, `effort`, `maxTokens`, `maxRetries`, `timeout` (en segundos), versiones
de prompt y `promptsSha256`.

#### Scenario: Huella de la ejecución
- **DADO** (GIVEN) la carpeta de la ejecución del escenario «Piloto completa»
- **CUANDO** (WHEN) se lee `run.json`
- **ENTONCES** (THEN) tiene `datasetVersion` `"v1"`, el SHA-256 del manifiesto del dataset de prueba, `models` `["claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5"]`, `classifierModel` `"claude-haiku-5-5"`, `provider` `"anthropic"`, `effort` `"low"`, `maxTokens` `16000`, `maxRetries` `0`, `timeoutSeconds` `600`, `invoicePromptVersion` y `deliveryNotePromptVersion` `"v1"` y `promptsSha256` de 64 ceros

### Requirement: Coste esperado de referencia
`CostEstimate` (`com.docintel.evaluation`) DEBE (MUST) calcular con `BigDecimal`, sin redondeo y con precios por millón de
tokens, el esperado de referencia de un documento y un modelo, con `c` los caracteres de su texto y `L` sus líneas en la
etiqueta: clasificación con entrada `1000 + ⌈min(c, 8000)/3⌉` y salida `100` a precio del clasificador, más, si no es
`UNSUPPORTED`, extracción con entrada `2200 + ⌈c/3⌉` y salida `900 + 100 × L` a precio del modelo.

#### Scenario: Esperado de una factura con Sonnet
- **DADO** (GIVEN) un documento `INVOICE` con `c` 1 500 y `L` 4, el modelo `claude-sonnet-5-5` (2/10) y el clasificador `claude-haiku-5-5` (0.10/0.50)
- **CUANDO** (WHEN) se calcula el esperado de referencia
- **ENTONCES** (THEN) es numéricamente `0.0186`

#### Scenario: Esperado de un no soportado
- **DADO** (GIVEN) un documento `UNSUPPORTED` con `c` 900 y el clasificador `claude-haiku-5-5`
- **CUANDO** (WHEN) se calcula el esperado de referencia con cualquier modelo
- **ENTONCES** (THEN) es numéricamente `0.00018`

#### Scenario: Texto largo en la clasificación
- **DADO** (GIVEN) un documento `UNSUPPORTED` con `c` 30 000 y el clasificador `claude-haiku-5-5`
- **CUANDO** (WHEN) se calcula el esperado de referencia
- **ENTONCES** (THEN) es numéricamente `0.0004167` (entrada 3 667 y salida 100)

### Requirement: Coste esperado calibrado
Si un modelo tiene intentos definitivos, su coste esperado DEBE (MUST) ser el de referencia multiplicado por el coste real de
esos intentos dividido entre el coste de referencia de esos mismos documentos.

#### Scenario: Esperado calibrado
- **DADO** (GIVEN) un modelo cuyos intentos definitivos costaron `0.05` en total, con un coste de referencia de `0.04` para esos documentos, y documentos pendientes con un coste de referencia de `0.40`
- **CUANDO** (WHEN) se calcula el esperado calibrado de los pendientes
- **ENTONCES** (THEN) es numéricamente `0.50`

### Requirement: Coste en el peor caso
El peor caso de un documento y un modelo DEBE (MUST) ser `(4000 + ⌈c/2⌉) × (entradaClasif + entradaModelo) / 10⁶ +
maxTokens × (salidaClasif + salidaModelo) / 10⁶`, sea cual sea su `expectedType`, porque el clasificador puede equivocarse.

#### Scenario: Peor caso con Opus
- **DADO** (GIVEN) un documento con `c` 1 200, el modelo `claude-opus-5-5` (4/20), el clasificador `claude-haiku-5-5` (0.10/0.50) y `maxTokens` 16 000
- **CUANDO** (WHEN) se calcula el peor caso
- **ENTONCES** (THEN) es numéricamente `0.34686`

### Requirement: Tope de gasto acumulado
El gasto acumulado DEBE (MUST) ser la suma, en todos los `<out>/*/attempts.jsonl`, del coste de las llamadas y del coste
imputado de cada intento. Antes de cada par (documento, modelo), si `gasto acumulado + peor caso > tope`, el ejecutor NO DEBE
llamar al LLM: guarda lo hecho, regenera el informe y termina con `CAP_REACHED` (código de salida 3). Si la suma es igual al
tope, DEBE continuar.

#### Scenario: Tope superado por el siguiente documento
- **DADO** (GIVEN) un gasto acumulado de `3.70`, un tope de `4.00` y un siguiente par con peor caso `0.34686`
- **CUANDO** (WHEN) se comprueba el tope
- **ENTONCES** (THEN) el par no se ejecuta

#### Scenario: Tope alcanzado justo
- **DADO** (GIVEN) un gasto acumulado de `3.65314`, un tope de `4.00` y un siguiente par con peor caso `0.34686`
- **CUANDO** (WHEN) se comprueba el tope
- **ENTONCES** (THEN) el par se ejecuta

#### Scenario: Parada por el tope en la piloto
- **DADO** (GIVEN) el ejecutor de prueba, el dataset de prueba y una carpeta de salida vacía
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend --max-usd=0.30`
- **ENTONCES** (THEN) el estado es `CAP_REACHED` y solo se han invocado los extractores de `inv-02` con Haiku y Sonnet
- **Y** hay 2 intentos definitivos y existen `report.md` y `report.json`

#### Scenario: Gasto de otras ejecuciones
- **DADO** (GIVEN) el ejecutor de prueba, el dataset de prueba y una carpeta de salida con otra ejecución, `r0`, cuyos intentos suman `3.80`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend --max-usd=4.00`
- **ENTONCES** (THEN) el estado es `CAP_REACHED` y solo se han invocado los extractores de `inv-02` con Haiku y Sonnet: el primer par de Opus no se ejecuta
- **Y** el plan y el informe muestran el gasto de todas las ejecuciones de la carpeta de salida

### Requirement: Coste imputado a llamadas sin metadatos
Si un intento `Failed` no trae metadatos de la llamada que falló, el ejecutor DEBE (MUST) guardarle como coste imputado el
peor caso de esa llamada (la parte de clasificación o la de extracción), salvo con `RATE_LIMITED`, `AUTHENTICATION_FAILED`,
`NOT_CONFIGURED` o `REQUEST_REJECTED`, que la API no cobra. Un intento sin resultado del pipeline imputa el peor caso del par.

#### Scenario: Tiempo agotado sin metadatos con el peor caso imputado
- **DADO** (GIVEN) una carpeta de salida con un único intento: no definitivo, de `claude-sonnet-5-5` (2/10), fallido en `EXTRACTION` por `TIMEOUT` sin metadatos, con la llamada de clasificación de coste `0.00016`, sobre un documento con `c` 1 200 y `maxTokens` 16 000
- **CUANDO** (WHEN) se calcula el gasto acumulado
- **ENTONCES** (THEN) el intento tiene un coste imputado de `0.1692` (4 600 × 2 / 10⁶ + 16 000 × 10 / 10⁶)
- **Y** el gasto acumulado es numéricamente `0.16936`

#### Scenario: Respuesta ilegible sin metadatos con el peor caso imputado
- **DADO** (GIVEN) el mismo intento, pero fallido en `EXTRACTION` por `INVALID_RESPONSE` sin metadatos
- **CUANDO** (WHEN) se calcula el gasto acumulado
- **ENTONCES** (THEN) el coste imputado es también `0.1692`

#### Scenario: Límite de peticiones sin coste imputado
- **DADO** (GIVEN) el mismo intento, pero fallido en `EXTRACTION` por `RATE_LIMITED` sin metadatos
- **CUANDO** (WHEN) se calcula el gasto acumulado
- **ENTONCES** (THEN) el coste imputado es `0` y el gasto acumulado es numéricamente `0.00016`

### Requirement: Piloto y proyección de la pasada completa
Al terminar una piloto confirmada, el ejecutor DEBE (MUST) mostrar el gasto real por modelo, el gasto acumulado y la
proyección de la fase `full` (esperado calibrado y peor caso de los pares pendientes, por modelo y en total) junto con la
orden exacta para lanzarla, y NO DEBE lanzarla. La fase `full` solo se ejecuta con una orden nueva del usuario.

#### Scenario: Proyección tras la piloto
- **DADO** (GIVEN) el ejecutor de prueba, el dataset de prueba y una carpeta de salida vacía
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) la salida contiene la proyección de la fase `full` con 1 documento pendiente por modelo y la orden `--run=r1 --phase=full --confirm-spend`
- **Y** el clasificador no se ha invocado con `uns-01`

### Requirement: Registro de intentos y reanudación
Cada intento DEBE (MUST) añadirse como una línea JSON a `attempts.jsonl` de la carpeta de la ejecución en cuanto termina,
vaciando el fichero al disco antes del siguiente par. Al empezar, el ejecutor DEBE leer los intentos y no repetir los pares con
un intento definitivo. Si la última línea está cortada o es ilegible, DEBE ignorarla con un aviso; si lo está otra línea,
DEBE terminar con `REFUSED`.

#### Scenario: Reanudación tras un corte
- **DADO** (GIVEN) el ejecutor de prueba con el extractor de `claude-sonnet-5-5` lanzando `ExtractionFailedException` con motivo `TIMEOUT` y sin metadatos al extraer `dn-01`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend` y después, con el extractor ya sin fallos, otra vez con los mismos argumentos
- **ENTONCES** (THEN) la primera ejecución termina con `INTERRUPTED` y deja 4 intentos definitivos y 1 no definitivo
- **Y** la segunda termina con `COMPLETED` tras invocar el clasificador 2 veces y los extractores solo de `dn-01` con Sonnet y Opus
- **Y** al final hay 6 intentos definitivos

#### Scenario: Última línea cortada
- **DADO** (GIVEN) un `attempts.jsonl` con 3 intentos definitivos válidos seguidos de la línea `{"docId":"dn-0`
- **CUANDO** (WHEN) se leen los intentos
- **ENTONCES** (THEN) se obtienen los 3 intentos y se registra un aviso

#### Scenario: Línea dañada en medio
- **DADO** (GIVEN) un `attempts.jsonl` cuya segunda de 3 líneas es `no es json`
- **CUANDO** (WHEN) el ejecutor de prueba se ejecuta con `--run=r1 --phase=full --confirm-spend` sobre la carpeta de la ejecución que lo contiene
- **ENTONCES** (THEN) el estado es `REFUSED` y no hay invocaciones de `classify` ni de `extract`

### Requirement: Fallos que dependen del modelo
Un intento DEBE (MUST) ser definitivo si el pipeline devuelve `Completed` o `Rejected`, o `Failed` con motivo `TRUNCATED`,
`REFUSED`, `EMPTY_RESPONSE` o `INVALID_RESPONSE`. Cuenta como resultado del modelo, guarda sus llamadas con metadatos y la
ejecución sigue.

#### Scenario: Respuesta no válida de un modelo
- **DADO** (GIVEN) el ejecutor de prueba con el extractor de `claude-opus-5-5` lanzando `INVALID_RESPONSE` con metadatos (3 000 y 1 200 tokens, coste `0.036`) al extraer `inv-02`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `COMPLETED` y hay 6 intentos definitivos
- **Y** el de `inv-02` con Opus es `FAILED` con etapa `EXTRACTION`, motivo `INVALID_RESPONSE` y 2 llamadas
- **Y** el gasto acumulado es numéricamente `0.11076`

### Requirement: Fallos que paran la ejecución
Con `Failed` por `RATE_LIMITED`, `PROVIDER_UNAVAILABLE` o `TIMEOUT`, el intento DEBE (MUST) guardarse como no definitivo y la
ejecución terminar con `INTERRUPTED` (código 4). Con `NOT_CONFIGURED`, `AUTHENTICATION_FAILED` o `REQUEST_REJECTED`, en
cualquier etapa y fase (un 400 puede ser falta de saldo), igual pero con `ABORTED` (código 5). En ambos casos se regenera el
informe.

#### Scenario: Credenciales rechazadas
- **DADO** (GIVEN) el ejecutor de prueba con el clasificador lanzando `AUTHENTICATION_FAILED` sin metadatos
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `ABORTED`, el clasificador se ha invocado 1 vez, ningún extractor se ha invocado y hay 1 intento no definitivo

#### Scenario: Rechazo de la petición al clasificar
- **DADO** (GIVEN) el ejecutor de prueba con el clasificador lanzando `REQUEST_REJECTED` sin metadatos
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `ABORTED`, ningún extractor se ha invocado y hay 1 intento no definitivo con motivo `REQUEST_REJECTED`

#### Scenario: Rechazo de la petición al extraer en la piloto
- **DADO** (GIVEN) el ejecutor de prueba con el extractor de `claude-sonnet-5-5` lanzando `REQUEST_REJECTED` sin metadatos al extraer `inv-02`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `ABORTED`, el extractor de `claude-opus-5-5` no se ha invocado y hay 1 intento definitivo y 1 no definitivo

#### Scenario: Rechazo de la petición al extraer en la pasada completa
- **DADO** (GIVEN) una copia del dataset de prueba a la que se añade `inv-01` como primer documento del manifiesto (antes de `inv-02`, sin `pilot`), una carpeta de la ejecución en la que el ejecutor de prueba ya ha completado la piloto (`inv-02` y `dn-01`) con `--run=r1` sobre esa misma copia, y el extractor de `claude-haiku-5-5` lanzando `REQUEST_REJECTED` sin metadatos al extraer `inv-01`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=full --confirm-spend` sobre esa copia
- **ENTONCES** (THEN) el estado es `ABORTED`, el intento de `inv-01` con Haiku no es definitivo y los extractores de Sonnet y Opus no se han invocado con `inv-01`

### Requirement: Registro ante errores inesperados
Si el pipeline lanza otra excepción o falla algo entre su resultado y el registro, el ejecutor DEBE (MUST) registrar en un
`finally` un intento no definitivo con las llamadas que ya conozca (ninguna si no hubo resultado) y su coste imputado, y
después propagar la excepción.

#### Scenario: Excepción inesperada durante un par
- **DADO** (GIVEN) el ejecutor de prueba con el clasificador lanzando `IllegalStateException("fallo interno")`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el ejecutor lanza esa misma excepción
- **Y** `attempts.jsonl` tiene 1 intento no definitivo de `inv-02` con Haiku, sin llamadas y con el peor caso del par como coste imputado

### Requirement: Resultados sin datos sensibles
Los ficheros de la carpeta de la ejecución (`run.json`, `attempts.jsonl`, `report.json` y `report.md`) NO DEBEN (MUST NOT)
contener la clave de la API, rutas absolutas ni el mensaje de los fallos: de un fallo solo se guardan la etapa y el motivo. Los
textos y valores de los documentos sintéticos sí pueden aparecer.

#### Scenario: Sin clave ni rutas absolutas
- **DADO** (GIVEN) `EvaluationApplication` con la clave `sk-ant-test-0000`, `base-url` apuntando al servidor HTTP falso local preparado para responder a cada clasificación con `[INVOICE]` y a cada extracción con la respuesta correcta de factura, y el dataset de prueba reducido a `inv-02` en una carpeta temporal con ruta absoluta
- **CUANDO** (WHEN) arranca con `--run=prueba --phase=pilot --confirm-spend` y las rutas absolutas de ese dataset y de una salida temporal en `--dataset` y `--out`
- **ENTONCES** (THEN) se crean `run.json`, `attempts.jsonl`, `report.json` y `report.md`
- **Y** ninguno contiene `"sk-ant-test-0000"`, la ruta absoluta del dataset ni la de la salida

#### Scenario: El mensaje del fallo no se guarda
- **DADO** (GIVEN) el ejecutor de prueba con el extractor de `claude-opus-5-5` lanzando `REQUEST_REJECTED` con el mensaje `"detalle-del-proveedor-123"`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend`
- **ENTONCES** (THEN) el estado es `ABORTED`, ningún fichero de la carpeta de la ejecución contiene `"detalle-del-proveedor-123"` y el intento guarda motivo `REQUEST_REJECTED`

### Requirement: Contenido de cada intento
Cada intento DEBE (MUST) guardar el id del documento, el modelo, la fase, si es definitivo, el instante en UTC, el tipo de
resultado, el resultado y el estado del pipeline, el código de rechazo, la clasificación con su motivo, la extracción
normalizada, los hallazgos, el origen y los caracteres de cada página, los avisos, las llamadas, el coste imputado y el tipo de
extracción, que es el de `ProcessingStep.Extraction` recibido con un `ProgressListener`.

#### Scenario: Intento guardado completo
- **DADO** (GIVEN) la carpeta de la ejecución del escenario «Piloto completa»
- **CUANDO** (WHEN) se lee en `attempts.jsonl` el intento de `inv-02` con `claude-sonnet-5-5`
- **ENTONCES** (THEN) tiene `docId` `"inv-02"`, `model` `"claude-sonnet-5-5"`, `phase` `"PILOT"`, `final` `true` y un `recordedAt` ISO-8601 que termina en `Z`
- **Y** tiene tipo `COMPLETED`, resultado `EXTRACTED`, estado `VALID`, clasificación `["INVOICE"]` con su motivo y validación `VALID` sin hallazgos
- **Y** su extracción tiene `number` con el `value`, la `page` y la `quote` de la etiqueta
- **Y** su tipo de extracción es `INVOICE`
- **Y** tiene 1 página con origen `NATIVE` y más de 0 caracteres, ningún aviso y 2 llamadas: `CLASSIFICATION` (`claude-haiku-5-5`, 1 100 y 100 tokens, 900 ms, coste `0.00016`) y `EXTRACTION` (`claude-sonnet-5-5`, 3 000 y 1 200 tokens, 4 000 ms, coste `0.018`)

### Requirement: Resultado de la comparación de un campo
`FieldComparison` (`com.docintel.evaluation`) DEBE (MUST) comparar solo el `value` esperado con el extraído y dar `CORRECTO`,
`OMITIDO` (esperado con valor, extraído ausente), `INVENTADO` (esperado ausente, extraído con valor) o `DISTINTO`. Dos
ausentes son `CORRECTO`. Si no hay extracción del tipo esperado, cada campo esperado DEBE dar `SIN_EXTRACCION`.

#### Scenario: Ausencias
- **DADO** (GIVEN) por separado: `dueDate` esperado ausente y extraído ausente; `series` esperado ausente y extraído `"A"`; `dueDate` esperado `2026-04-01` y extraído ausente
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) los resultados son `CORRECTO`, `INVENTADO` y `OMITIDO`

#### Scenario: Sin extracción del tipo esperado
- **DADO** (GIVEN) una etiqueta `INVOICE` y un intento `FAILED` con motivo `TRUNCATED`, y por separado un intento `COMPLETED` con una extracción de albarán
- **CUANDO** (WHEN) se comparan los campos
- **ENTONCES** (THEN) en los dos casos los 17 campos de cabecera de la factura dan `SIN_EXTRACCION`

### Requirement: Reglas de comparación por clase de campo
Los decimales DEBEN (MUST) compararse con `compareTo`; `packageCount`, fechas y `receiptSignaturePresent`, por igualdad;
`taxId`, tras pasar a mayúsculas y quitar espacios, guiones, puntos y el prefijo `ES`; y `currency`, sin distinguir
mayúsculas.

#### Scenario: Importes con distinta escala
- **DADO** (GIVEN) `total` esperado `181.50` y extraído `181.5`
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) el resultado es `CORRECTO`

#### Scenario: Importe distinto
- **DADO** (GIVEN) `total` esperado `181.50` y extraído `180.00`
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) el resultado es `DISTINTO`

#### Scenario: Identificadores fiscales normalizados
- **DADO** (GIVEN) `issuer.taxId` esperado `"B12345674"` y, por separado, extraídos `"b-1234.5674"`, `"ESB12345674"` y `"B12345678"`
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) los dos primeros son `CORRECTO` y el tercero `DISTINTO`

#### Scenario: Fechas
- **DADO** (GIVEN) `issueDate` esperado `2026-03-02` y, por separado, extraídos `2026-03-02` y `2026-02-03`
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) el primero es `CORRECTO` y el segundo `DISTINTO`

#### Scenario: Moneda y firma
- **DADO** (GIVEN) por separado: `currency` esperado `"EUR"` y extraído `"eur"`; `receiptSignaturePresent` esperado `true` y extraído ausente
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) los resultados son `CORRECTO` y `OMITIDO`

### Requirement: Reglas de comparación de textos
Los textos DEBEN (MUST) compararse tras normalizar a NFC, quitar los espacios de los extremos, reducir cada secuencia de
espacios en blanco (con saltos de línea, U+00A0 y U+202F) a uno y pasar a minúsculas con `Locale.ROOT`, sin quitar tildes. En
`address` y `deliveryAddress`, cada `,` cuenta como un espacio antes de reducir los espacios.

#### Scenario: Textos con espacios y mayúsculas
- **DADO** (GIVEN) `issuer.name` esperado `"Suministros Levante SL"` y, por separado, extraídos `"  SUMINISTROS Levante\n SL "`, `"Suministros Levante S.L."` y `"Suministros Lévante SL"`
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) el primero es `CORRECTO` y los otros dos `DISTINTO`

#### Scenario: Direcciones con coma o salto de línea
- **DADO** (GIVEN) `issuer.address` esperado `"C/ Mayor 1, 46001 Valencia"` y, por separado, extraídos `"C/ Mayor 1\n46001 Valencia"` y `"C/ Mayor 1, 46002 Valencia"`
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) el primero es `CORRECTO` y el segundo `DISTINTO`
- **Y** en `issuer.name` la coma sí cuenta: `"Talleres, Norte SA"` frente a `"Talleres Norte SA"` es `DISTINTO`

### Requirement: Campos de cabecera evaluados
Los campos de cabecera evaluados DEBEN (MUST) ser todos los campos hoja de `InvoiceExtraction` o `DeliveryNoteExtraction`
que no están en `lines` ni en `taxBreakdown`, incluidas las partes y la retención, en el orden en que los declaran los records:
17 en una factura y 16 en un albarán.

#### Scenario: Campos de una factura y de un albarán
- **DADO** (GIVEN) la etiqueta de `inv-01` y la de `dn-01`
- **CUANDO** (WHEN) se listan sus campos de cabecera evaluados
- **ENTONCES** (THEN) los de la factura son, en orden, `number`, `series`, `issueDate`, `dueDate`, `taxableBase`, `total`, `currency`, `paymentMethod`, `issuer.name`, `issuer.taxId`, `issuer.address`, `recipient.name`, `recipient.taxId`, `recipient.address`, `withholding.base`, `withholding.rate` y `withholding.amount`
- **Y** los del albarán son, en orden, `number`, `date`, `deliveryAddress`, `orderReference`, `relatedInvoiceNumber`, `carrier`, `packageCount`, `totalWeight`, `weightUnit`, `receiptSignaturePresent`, `total`, `currency`, `supplier.name`, `supplier.taxId`, `customer.name` y `customer.taxId`

### Requirement: Acierto por campo
Por modelo, sobre los campos de cabecera, DEBEN (MUST) darse el acierto global (`CORRECTO` ÷ todos), el acierto en campos con
valor esperado (`CORRECTO` ÷ campos con valor esperado), el número de `INVENTADO` y, por ruta, cuántas veces falla cada modelo
y con qué resultado.

#### Scenario: Acierto con un fallo de cada clase
- **DADO** (GIVEN) una factura esperada con 12 de sus 17 campos de cabecera con valor, y una extracción igual salvo `total` `180.00` en lugar de `181.50`, `dueDate` ausente en lugar de `2026-04-01` y `series` `"A"` en lugar de ausente
- **CUANDO** (WHEN) se calcula el acierto por campo
- **ENTONCES** (THEN) el acierto global es `82.4` % (14 de 17), el acierto en campos con valor es `83.3` % (10 de 12) y hay 1 `INVENTADO`
- **Y** la tabla de fallos tiene `total` (`DISTINTO`), `dueDate` (`OMITIDO`) y `series` (`INVENTADO`), con 1 fallo cada uno

### Requirement: Acierto de líneas y del desglose de IVA
Las líneas DEBEN (MUST) compararse por posición, y una línea es correcta si todos sus campos son `CORRECTO`. Por modelo, el
acierto es la suma de líneas correctas ÷ la suma, por documento, del máximo entre líneas esperadas y extraídas, junto con el
número de documentos con el número exacto de líneas. Sin extracción del tipo esperado, el documento aporta 0 correctas. El
desglose de IVA (`base`, `rate`, `amount`) se mide igual.

#### Scenario: Línea distinta y línea de más
- **DADO** (GIVEN) una factura esperada con 4 líneas y una extracción con 5 líneas, en la que las 3 primeras coinciden, la cuarta tiene `quantity` `5` en lugar de `6` y la quinta sobra
- **CUANDO** (WHEN) se calcula el acierto de líneas
- **ENTONCES** (THEN) es `60.0` % (3 de 5) y el documento no cuenta como número exacto de líneas

#### Scenario: Desglose de IVA correcto
- **DADO** (GIVEN) una factura esperada con `taxBreakdown` `[(100.00, 21, 21.00), (50.00, 10, 5.00)]` y una extracción con `[(100.0, 21.00, 21), (50, 10, 5.0)]`
- **CUANDO** (WHEN) se calcula el acierto del desglose
- **ENTONCES** (THEN) es `100.0` %

### Requirement: Acierto de la clasificación
Por modelo, sobre el conjunto común, un documento DEBE (MUST) contar como bien clasificado si su intento definitivo tiene una
clasificación de un único candidato igual a `expectedType`, o es un `Failed` en `EXTRACTION` cuyo tipo de extracción guardado
es `expectedType`. Una clasificación ambigua, un fallo en `CLASSIFICATION`, un rechazo o `NO_TEXT` son error. El informe la
da aparte e indica que el clasificador es el mismo.

#### Scenario: Ambigua y fallida cuentan como error
- **DADO** (GIVEN) tres intentos definitivos de un modelo: una factura clasificada `[INVOICE]`, un albarán clasificado `[INVOICE, DELIVERY_NOTE]` y un no soportado `FAILED` en `CLASSIFICATION` con motivo `INVALID_RESPONSE`
- **CUANDO** (WHEN) se calcula el acierto de la clasificación
- **ENTONCES** (THEN) es `33.3` % (1 de 3)

#### Scenario: Fallo al extraer con la clasificación correcta
- **DADO** (GIVEN) el ejecutor de prueba, el dataset de prueba y el extractor de `claude-haiku-5-5` lanzando `TRUNCATED` con metadatos al extraer `inv-02`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=pilot --confirm-spend` y se lee el `report.json` que deja
- **ENTONCES** (THEN) el estado es `COMPLETED` y el intento de `inv-02` con Haiku es definitivo, `FAILED` en `EXTRACTION`, con tipo de extracción `INVOICE`
- **Y** `inv-02` sigue en el conjunto común de extracción, Haiku tiene 17 `SIN_EXTRACCION` en ese documento y su acierto de clasificación es `100.0` %

### Requirement: Citas sin respaldo
Por modelo, el porcentaje de citas sin respaldo DEBE (MUST) ser el número de hallazgos `SIN_RESPALDO` ÷ el número de campos
hoja con valor de las extracciones `EXTRACTED`: los de cabecera (que ya incluyen la retención) más los de líneas y desglose,
cada campo una sola vez.

#### Scenario: Dos citas sin respaldo
- **DADO** (GIVEN) intentos `EXTRACTED` de un modelo con 40 campos con valor en total y 2 hallazgos `SIN_RESPALDO`
- **CUANDO** (WHEN) se calcula el porcentaje de citas sin respaldo
- **ENTONCES** (THEN) es `5.0` %

#### Scenario: Sin extracciones
- **DADO** (GIVEN) un modelo sin ningún intento `EXTRACTED`
- **CUANDO** (WHEN) se calcula el porcentaje de citas sin respaldo
- **ENTONCES** (THEN) el valor es `null` y el informe muestra `—`

#### Scenario: Retención contada una vez
- **DADO** (GIVEN) una extracción de factura `EXTRACTED` con 10 campos de cabecera con valor (3 de ellos de `withholding`), 2 líneas con sus 4 campos con valor y 1 entrada de desglose con sus 3 campos con valor, y 1 hallazgo `SIN_RESPALDO`
- **CUANDO** (WHEN) se calcula el porcentaje de citas sin respaldo
- **ENTONCES** (THEN) el denominador es 21 y el porcentaje, `4.8` %

### Requirement: Acuerdo con la decisión esperada y errores sembrados
El estado observado DEBE (MUST) ser el de la validación con resultado `EXTRACTED`, `UNSUPPORTED` con resultado `UNSUPPORTED`,
`AMBIGUOUS` o `NO_TEXT` con esos resultados, y `FAILED` o `REJECTED` si no hay `Completed`. Por modelo, el acuerdo es el
porcentaje de documentos con estado observado igual a `expectedDecision`, y la detección de errores sembrados, el porcentaje
de hallazgos esperados (código y ruta) observados.

#### Scenario: Acuerdo con un desacuerdo y un fallo
- **DADO** (GIVEN) cuatro intentos definitivos: esperado `VALID` y observado `VALID`; esperado `VALID` y observado `NEEDS_REVIEW`; esperado `NEEDS_REVIEW` y observado `NEEDS_REVIEW`; esperado `VALID` y `FAILED` en `EXTRACTION` con tipo de extracción `INVOICE` (el documento sigue en el conjunto común de extracción)
- **CUANDO** (WHEN) se calcula el acuerdo
- **ENTONCES** (THEN) es `50.0` % (2 de 4)

#### Scenario: Ambigua frente a revisión esperada
- **DADO** (GIVEN) un documento con `expectedDecision` `NEEDS_REVIEW` y un intento `COMPLETED` con resultado `AMBIGUOUS` y estado `NEEDS_REVIEW`, y otro con resultado `NO_TEXT`
- **CUANDO** (WHEN) se calcula el estado observado
- **ENTONCES** (THEN) son `AMBIGUOUS` y `NO_TEXT`, y ninguno cuenta como acuerdo

#### Scenario: Error sembrado detectado
- **DADO** (GIVEN) el documento `inv-12`, que espera `NIF_INVALIDO` en `issuer.taxId`, y un intento cuyos hallazgos son `NIF_INVALIDO` en `issuer.taxId` y `SIN_RESPALDO` en `total`
- **CUANDO** (WHEN) se calcula la detección de errores sembrados
- **ENTONCES** (THEN) es `100.0` % (1 de 1)

### Requirement: Latencia y tokens
Por modelo, DEBEN (MUST) darse la latencia media (ms, `HALF_UP`) y p90 (posición `⌈0,9 × n⌉` de la lista ordenada; `null` sin
llamadas) y la suma y media por documento de los tokens de las llamadas `EXTRACTION` del conjunto común de extracción, y la
suma y media de los tokens de las llamadas `CLASSIFICATION` del conjunto común.

#### Scenario: Media y p90
- **DADO** (GIVEN) latencias de extracción de 1 000, 2 000, 3 000, 4 000, 5 000, 6 000, 7 000, 8 000, 9 000 y 10 000 ms
- **CUANDO** (WHEN) se calculan
- **ENTONCES** (THEN) la media es 5 500 ms y el p90, 9 000 ms

#### Scenario: Media con redondeo y un solo valor
- **DADO** (GIVEN) por separado las latencias `[1000, 1001]` y `[1234]`
- **CUANDO** (WHEN) se calculan
- **ENTONCES** (THEN) la primera da media 1 001 y p90 1 001, y la segunda media 1 234 y p90 1 234

#### Scenario: Latencia y tokens del conjunto común de extracción
- **DADO** (GIVEN) el caso del escenario «Documento mal clasificado solo por un modelo»
- **CUANDO** (WHEN) se calculan latencia y tokens de extracción
- **ENTONCES** (THEN) solo cuentan las llamadas `EXTRACTION` de `inv-02` en los tres modelos, y los tokens de clasificación cuentan las llamadas `CLASSIFICATION` de los 3 documentos del conjunto común

### Requirement: Coste por modelo
Por modelo, el coste total DEBE (MUST) ser la suma de las llamadas y del coste imputado de todos sus intentos, definitivos o
no, y el coste por documento, el coste de sus intentos definitivos del conjunto común ÷ el número de documentos del conjunto
común.

#### Scenario: Coste total y por documento
- **DADO** (GIVEN) un modelo con 3 intentos definitivos de coste `0.03`, `0.04` y `0.05`, los tres del conjunto común, y un intento no definitivo cuyas llamadas suman `0.01`, sin coste imputado
- **CUANDO** (WHEN) se calcula el coste
- **ENTONCES** (THEN) el coste total es numéricamente `0.13` y el coste por documento, `0.04`

### Requirement: Conjunto común de comparación
El conjunto común DEBE (MUST) ser el de los documentos con intento definitivo para los tres modelos. El conjunto común de
extracción DEBE ser el de los documentos del conjunto común que los tres pipelines clasificaron bien. El acierto por campo, de
líneas y del desglose, las citas, el acuerdo, los errores sembrados y la conclusión DEBEN usar el de extracción. El informe
DEBE dar los dos recuentos sobre el total del dataset.

#### Scenario: Un modelo con un documento menos
- **DADO** (GIVEN) intentos definitivos de 26 documentos con Haiku y Sonnet y de 25 con Opus
- **CUANDO** (WHEN) se genera el informe
- **ENTONCES** (THEN) las métricas de calidad de los tres modelos usan los mismos 25 documentos y el informe dice `25 de 26`

#### Scenario: Documento mal clasificado solo por un modelo
- **DADO** (GIVEN) intentos definitivos de `inv-02`, `dn-01` y `uns-01` con los tres modelos, todos bien clasificados salvo `dn-01` en el pipeline de Haiku, clasificado `[INVOICE]`
- **CUANDO** (WHEN) se genera el informe
- **ENTONCES** (THEN) el conjunto común tiene 3 documentos y el conjunto común de extracción, 2 (`inv-02` y `uns-01`)
- **Y** el acierto por campo, las líneas, las citas, el acuerdo y la conclusión de los tres modelos usan solo esos 2 documentos
- **Y** el acierto de clasificación de Haiku es `66.7` % y el de los otros dos, `100.0` %, calculados sobre los 3

### Requirement: Informe en Markdown y JSON
Al terminar cualquier ejecución confirmada, por el motivo que sea, y con `--phase=report`, el ejecutor DEBE (MUST) escribir
`report.json` y `report.md` en la carpeta de la ejecución, a partir de `run.json`, `attempts.jsonl` y el dataset, con la
configuración, el tope, el gasto, la tabla comparativa, los campos que falla cada modelo, el detalle de cada fallo, la
conclusión automática y las notas (dataset sintético, coste estimado, mismo clasificador). `report` NO DEBE llamar al LLM.

#### Scenario: Informe de la piloto con extracciones perfectas
- **DADO** (GIVEN) la carpeta de la ejecución del escenario «Piloto completa»
- **CUANDO** (WHEN) se lee `report.json`
- **ENTONCES** (THEN) los tres modelos tienen acierto de clasificación, acierto global por campo, acierto de líneas y acuerdo con la decisión de `100.0` %, y citas sin respaldo de `0.0` %
- **Y** la latencia media y p90 son 2 000 ms con Haiku, 4 000 ms con Sonnet y 8 000 ms con Opus
- **Y** el coste total es numéricamente `0.00212` con Haiku, `0.03632` con Sonnet y `0.07232` con Opus
- **Y** la conclusión automática nombra `claude-haiku-5-5`
- **Y** `report.md` contiene una fila de la tabla comparativa por modelo y las frases `2 de 3` del conjunto común y `2 de 3` del conjunto común de extracción

#### Scenario: Recalcular el informe sin gastar
- **DADO** (GIVEN) la carpeta de la ejecución del escenario «Piloto completa» sin `report.md` ni `report.json`
- **CUANDO** (WHEN) se ejecuta con `--run=r1 --phase=report`
- **ENTONCES** (THEN) se crean `report.md` y `report.json` iguales a los de la piloto y no hay invocaciones de `classify` ni de `extract`

#### Scenario: Informe de una ejecución inexistente
- **DADO** (GIVEN) una carpeta de salida sin la carpeta `r9`
- **CUANDO** (WHEN) se ejecuta con `--run=r9 --phase=report`
- **ENTONCES** (THEN) el estado es `REFUSED` y el mensaje contiene `"r9"`

### Requirement: Conclusión automática
La conclusión DEBE (MUST) nombrar como «mejor relación calidad/coste» el modelo de menor coste por documento entre los que
quedan a 2,0 puntos o menos del mejor acierto global por campo; con empate de coste, el de mayor acierto, y después el primero
en el orden de los modelos.

#### Scenario: Conclusión entre modelos cercanos
- **DADO** (GIVEN) aciertos globales por campo de `80.0` % con Haiku, `90.5` % con Sonnet y `91.0` % con Opus, y costes por documento de `0.001`, `0.02` y `0.04`
- **CUANDO** (WHEN) se calcula la conclusión automática
- **ENTONCES** (THEN) nombra `claude-sonnet-5-5`

### Requirement: Independencia del módulo evaluation
Ningún módulo DEBE (MUST) depender de `com.docintel.evaluation..`. `evaluation` NO DEBE depender de `com.anthropic..`,
`com.docintel.extraction.adapter..`, `com.docintel.review..` ni de `..internal..` de otros módulos, y de
`com.docintel.document..` solo de los tipos que lista su escenario. Solo `com.docintel.evaluation.app..` PUEDE depender de
`org.springframework..`.

#### Scenario: Reglas de arquitectura de evaluation
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) ninguna clase fuera de `com.docintel.evaluation..` depende de `com.docintel.evaluation..`
- **Y** ninguna clase de `com.docintel.evaluation..` depende de `com.anthropic..`, `com.docintel.extraction.adapter..` ni `com.docintel.review..`
- **Y** ninguna clase de `com.docintel.evaluation..` depende de `com.docintel.processing.internal..`, `com.docintel.extraction.internal..`, `com.docintel.validation.internal..` ni `com.docintel.review.internal..`
- **Y** dentro de `com.docintel.document..`, las clases de `com.docintel.evaluation..` solo dependen de `DocumentPipeline`, `DocumentPipelineProperties`, `PipelineResult` (y sus records anidados), `PipelineStage`, `PipelineOutcome`, `DocumentStatus`, `LlmUsage`, `LlmCall`, `ProgressListener` y `ProcessingStep` (y sus records anidados)
- **Y** ninguna clase de `com.docintel.evaluation..` fuera de `com.docintel.evaluation.app..` depende de `org.springframework..`

### Requirement: Tests de la evaluación sin LLM real
Los tests de la evaluación NO DEBEN (MUST NOT) llamar a la API real: usan dobles o el servidor HTTP falso local, y los que
arrancan `EvaluationApplication` DEBEN comprobar antes de arrancar que `base-url` es `http://127.0.0.1`. Ningún test DEBE
escribir en `evaluation/dataset/` ni en `docs/evaluacion/` del repositorio, salvo el de la etiqueta `dataset`.

#### Scenario: Build por defecto sin gasto
- **DADO** (GIVEN) las dependencias de Maven ya descargadas y la variable `ANTHROPIC_API_KEY` sin definir
- **CUANDO** (WHEN) se ejecuta `./mvnw -o verify` desde `backend/`
- **ENTONCES** (THEN) el build termina en verde
- **Y** `docs/evaluacion/` y `evaluation/dataset/` del repositorio no cambian

#### Scenario: Base-url que no es de bucle local
- **DADO** (GIVEN) el soporte de los tests de `com.docintel.evaluation.app` con `docintel.extraction.claude.base-url=https://api.anthropic.com`
- **CUANDO** (WHEN) se prepara el contexto
- **ENTONCES** (THEN) falla antes de arrancarlo, con un mensaje que contiene `"127.0.0.1"`
