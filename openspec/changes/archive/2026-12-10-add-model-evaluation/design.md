# Diseño: add-model-evaluation

## Contexto

El pipeline completo ya existe (`DocumentPipeline`: PDF, OCR, clasificación, extracción y validación) y registra tokens,
latencia y coste de cada llamada. Falta un dataset con la respuesta correcta conocida y un ejecutor que pase ese dataset por
el pipeline con varios modelos de extracción, sin gastar más de lo que el usuario acepta.

Datos reales ya medidos (bitácora), que sirven de referencia para las estimaciones:

| Llamada | Modelo | Entrada | Salida | Coste |
|---|---|---|---|---|
| Extracción de la factura `F-2026/001` (1 página, 2 líneas), `effort low` | `claude-opus-5-5` | 2 380 | 1 083 | 0,031 USD |
| Clasificación de la misma factura | `claude-haiku-5-5` | 1 075 | 92 | 0,00015 USD |

Restricciones: menos de 5 USD en total, ningún test llama al LLM, la demo (`proyectollm-*`, su volumen y el puerto 8080) no
se toca, y `evaluation` no importa el SDK ni el adaptador de Claude.

## Decisión 1: generador en Java con PDFBox, dentro de los tests del backend

| Opción | A favor | En contra |
|---|---|---|
| **Java + PDFBox (elegida)** | Ya es dependencia. Mismo lenguaje que el evaluador: la etiqueta se construye con los records de `extraction` (`InvoiceExtraction`, `DeliveryNoteExtraction`) desde los mismos datos que se dibujan. Control total de los metadatos del PDF, así que los bytes son reproducibles. Las comprobaciones de coherencia corren gratis en `./mvnw verify`. El escaneado se hace renderizando la página con `PDFRenderer` y metiendo solo la imagen | Maquetar a mano con coordenadas es más trabajoso que con HTML y CSS |
| Chromium de Playwright (`frontend/e2e/pdfs.ts`) | Maquetación con HTML y CSS, más vistosa | Depende de Node y de descargar Chromium. Chromium mete fechas e identificadores en el PDF, así que no es byte a byte reproducible. La etiqueta se generaría en TypeScript y se compararía en Java: dos fuentes de verdad |

El generador vive en `backend/src/test/java/com/docintel/evaluation/dataset/`. La regla «solo `processing` usa PDFBox» se
aplica al código de producción, y el generador no lo es. Se escribe con `./mvnw -Pdataset -Dgroups=dataset test` (etiqueta
JUnit `dataset`, excluida por defecto y en los perfiles `ocr` y `llm`). Los ficheros resultantes se suben al repositorio y el
ejecutor los lee de ahí: la evaluación no depende de regenerarlos.

Fuente: Helvetica estándar con `WinAnsiEncoding`, que cubre `á é í ó ú ñ ü º ª €`. Metadatos fijos: `CreationDate` y
`ModDate` `2026-12-09T00:00:00Z`, `Producer` `docintel-dataset-generator/1` y `/ID` derivado de la semilla y del id del
documento. Escaneados: la página se renderiza a 200 ppp en escala de grises, se le añade ruido leve y un giro de como mucho
0,5°, ambos con la semilla, y se guarda como imagen sin pérdida, sin capa de texto.

## Decisión 2: composición del dataset `v1`

Semilla `20261209`. Datos inventados: nombres de empresa y calles salen de un catálogo fijo del generador. Los NIF/CIF se
generan con su carácter de control correcto (salvo el error sembrado) a partir de números aleatorios con la semilla.

| Id | Tipo | Maq. | Págs. | Características | Decisión esperada | Hallazgos esperados |
|---|---|---|---|---|---|---|
| `inv-01` | Factura | A | 1 | IVA 21 %, 2 líneas | `VALID` | — |
| `inv-02` | Factura | B | 1 | IVA 21 % y 10 %, 4 líneas. **Piloto** | `VALID` | — |
| `inv-03` | Factura | C | 1 | IVA 21 %, 10 % y 4 %, 6 líneas | `VALID` | — |
| `inv-04` | Factura | A | 1 | Servicios profesionales, IVA 21 %, IRPF 15 %, 1 línea | `VALID` | — |
| `inv-05` | Factura | B | 1 | IVA 21 %, IRPF 7 %, 2 líneas | `VALID` | — |
| `inv-06` | Factura | C | 2 | IVA 21 %, 25 líneas, totales en la página 2 | `VALID` | — |
| `inv-07` | Factura | A | 3 | IVA 21 % y 10 %, 40 líneas | `VALID` | — |
| `inv-08` | Factura | B | 1 | Fechas «2 de marzo de 2026», importes con miles (`12.345,67`), 3 líneas | `VALID` | — |
| `inv-09` | Factura | C | 1 | Sin serie, sin vencimiento ni forma de pago, 2 líneas | `VALID` | — |
| `inv-10` | Factura | A | 1 | **Escaneada**, IVA 21 %, 2 líneas | `VALID` | — |
| `inv-11` | Factura | B | 1 | **Escaneada**, IVA 21 % y 10 %, 4 líneas | `VALID` | — |
| `inv-12` | Factura | C | 1 | NIF del emisor con control incorrecto, 3 líneas | `NEEDS_REVIEW` | `NIF_INVALIDO` en `issuer.taxId` |
| `inv-13` | Factura | A | 1 | Total impreso que no cuadra (+10,00), 3 líneas | `NEEDS_REVIEW` | `TOTAL_INCOHERENTE` en `total` |
| `inv-14` | Factura | B | 1 | Vencimiento anterior a la emisión, 3 líneas | `NEEDS_REVIEW` | `VENCIMIENTO_ANTERIOR_A_EMISION` en `dueDate` |
| `inv-15` | Factura | C | 1 | Suma de líneas distinta de la base (−5,00), 3 líneas | `NEEDS_REVIEW` | `SUMA_LINEAS_INCOHERENTE` en `taxableBase` |
| `dn-01` | Albarán | A | 1 | Valorado, con total y «Recibí conforme», 3 líneas. **Piloto** | `VALID` | — |
| `dn-02` | Albarán | B | 1 | Sin importes, con firma, 5 líneas | `VALID` | — |
| `dn-03` | Albarán | C | 1 | Sin importes, sin firma, 4 líneas | `VALID` | — |
| `dn-04` | Albarán | A | 2 | Valorado, sin firma, 20 líneas | `VALID` | — |
| `dn-05` | Albarán | B | 1 | Sin importes, con firma; pedido, factura relacionada, transportista, bultos y peso, 6 líneas | `VALID` | — |
| `dn-06` | Albarán | C | 1 | **Escaneado**, sin importes, con firma, 3 líneas | `VALID` | — |
| `dn-07` | Albarán | A | 1 | **No valorado** (sin importes), sin firma, una cantidad `0`, 3 líneas | `NEEDS_REVIEW` | `CANTIDAD_NO_POSITIVA` en `lines[1].quantity` |
| `dn-08` | Albarán | B | 1 | Valorado con total que no cuadra, con firma, 3 líneas | `NEEDS_REVIEW` | `SUMA_LINEAS_INCOHERENTE` en `total` |
| `uns-01` | No soportado | A | 1 | Presupuesto (parecido a una factura) | `UNSUPPORTED` | — |
| `uns-02` | No soportado | B | 2 | Contrato de arrendamiento | `UNSUPPORTED` | — |
| `uns-03` | No soportado | C | 1 | **Escaneado**: carta de recordatorio de pago, sin importes desglosados | `UNSUPPORTED` | — |

Hay 4 escaneados en total: 2 facturas, 1 albarán y 1 no soportado (la petición pedía 2 o 3 escaneados de facturas y
albaranes; el cuarto prueba la clasificación tras el OCR). Las maquetaciones cambian la posición de los bloques, los rótulos
(«Nº factura» / «Factura nº» / «Número»; «NIF» / «CIF» / «N.I.F.»; «Base imponible» / «Base»; «Cuota» / «IVA») y el formato
de las fechas.

Direcciones: el emisor, el receptor, el proveedor y la dirección de entrega se imprimen en dos líneas (calle y número; código
postal y población). En la etiqueta, `value` es `"<línea 1>, <línea 2>"` y `quote` es `"<línea 1> <línea 2>"`, que es como
la validación ve el salto de línea. Al comparar `address` y `deliveryAddress`, la coma cuenta como un espacio (decisión 9).

La piloto usa `inv-02` y `dn-01`: una factura con dos tipos de IVA y un albarán valorado. Así se prueba en real el esquema del
albarán, que todavía no se ha enviado nunca a la API (bitácora).

## Decisión 3: reutilizar `DocumentPipeline` tal cual

La regla actual dice que nadie depende de `document`. Hay dos caminos:

- **Usar `DocumentPipeline` (elegido).** Se mide exactamente el flujo de la demo: el mismo extracto para clasificar, el
  mismo enrutado, la misma validación y los mismos metadatos. Hace falta una excepción acotada: `evaluation` solo puede
  depender del paquete `com.docintel.document` (sin subpaquetes), nunca de `document.api`, `document.persistence` ni
  `document.config`. `evaluation` es, igual que `document`, una capa superior que orquesta; nadie depende de ella.
- Copiar la orquestación en `evaluation`. Se descarta: dos copias del flujo acabarían siendo distintas y la evaluación
  mediría algo que no es la demo.

La excepción se limita a los tipos que hacen falta: `DocumentPipeline`, `DocumentPipelineProperties`, `PipelineResult` (con
sus records), `PipelineStage`, `PipelineOutcome`, `DocumentStatus`, `LlmUsage`, `LlmCall`, `ProgressListener` y
`ProcessingStep` (con sus records). Tampoco puede usar las clases
`internal` de ningún módulo.

El pipeline se construye con `DocumentPipelineProperties.defaults()`, el `PdfTextExtractor` y el `DocumentClassifier` de
siempre y el extractor del modelo de turno.

## Decisión 4: extractor por modelo con un puerto propio

`evaluation` necesita un `DocumentExtractor` por modelo y el precio de cada modelo, pero no puede ver
`ClaudeDocumentExtractor` ni `ClaudeProperties`. Se añade a la API pública de `extraction`:

```java
public interface DocumentExtractorFactory extends AutoCloseable {
    DocumentExtractor forModel(String model);   // misma configuración que el extractor de la demo salvo el modelo
    ExtractorSettings settings();               // provider, configured, effort, maxTokens, maxRetries, timeout,
                                                // versiones de prompt y promptsSha256
    Optional<TokenPrice> price(String model);   // USD por millón de tokens de entrada y de salida
    void close();
}
```

`ClaudeDocumentExtractorFactory` copia `ClaudeProperties` cambiando solo `model`. Así los tres modelos reciben el mismo
`output_config.effort` (`low`, el de la configuración actual) y los mismos `max_tokens` (16 000), siempre enviados de forma
explícita: Haiku 5.5 y Opus 5.5 usarían `medium` si no se enviara. Guarda un extractor por modelo y los cierra todos al
cerrarse. El precio también vale para el modelo de clasificación, porque los precios son comunes. `promptsSha256` es el
SHA-256 de los dos prompts y los dos esquemas que se envían: si alguien edita `prompts/invoice/v1.md` sin cambiar de versión, la
huella cambia y no se mezclan resultados.

## Decisión 5: un contexto de Spring propio, sin autoconfiguración

El ejecutor necesita los mismos beans que la demo (OCR con Tesseract, clasificador, precios, la clave de
`ANTHROPIC_API_KEY`), pero nada de PostgreSQL, Flyway, JPA ni servidor web.

- `EvaluationApplication` (paquete `com.docintel.evaluation.app`) es una `@SpringBootConfiguration` **sin**
  `@EnableAutoConfiguration`, que escanea solo `com.docintel.processing.config`, `com.docintel.extraction.adapter.claude.config`
  y `com.docintel.evaluation.app`. Sin autoconfiguración no se crea `DataSource`, no corre Flyway y no hay servidor web; además
  arranca con `WebApplicationType.NONE` y con el perfil de Spring `evaluation`. El escaneo por nombre de paquete no crea
  dependencias de clase hacia el adaptador.
- Todas las clases de `evaluation.app` llevan `@Profile("evaluation")`. El escaneo de `BackendApplication` las ve, pero la
  demo nunca activa ese perfil, así que no se cargan.
- Orden: `./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="--run=<id> --phase=<fase> [--confirm-spend]"` desde
  `backend/`. `spring-boot:run` compila, pero no ejecuta los tests.
- **Clase principal.** Con dos clases con `main`, el plugin de Spring Boot ya no sabe cuál meter en el jar y el `package` del
  `Dockerfile` de la demo fallaría. Por eso el `pom.xml` fija `start-class` en `com.docintel.BackendApplication` (el padre de
  Spring Boot la usa como `mainClass` de `run` y `repackage`), y el perfil `eval` solo la cambia a `EvaluationApplication`.
  Una propiedad `spring-boot.run.main-class` no bastaría, porque la configuración explícita del padre tiene prioridad.
- **Sin reintentos y con más tiempo.** `application-evaluation.properties` fija `docintel.extraction.claude.max-retries=0`
  y `timeout=600s` (el clasificador comparte los dos valores). Con reintentos, un `TIMEOUT` podría esconder hasta 3
  llamadas cobradas sin metadatos; Opus a unos 61 tokens/s tarda unos 260 s en llegar a 16 000 tokens, así que 300 s es
  justo. El ejecutor se niega a gastar si `maxRetries` no es 0, y los dos valores van en la huella.
- Rutas por defecto, relativas a `backend/`: dataset `../evaluation/dataset/v1` e informes `../docs/evaluacion`.
- Toda la lógica (argumentos, plan, estimación, tope, registro, comparación, métricas, informe y el bucle) está en
  `com.docintel.evaluation`, sin Spring, y se prueba con dobles. `evaluation.app` solo conecta los beans y traduce el estado
  final a un código de salida.

Alternativa descartada: un test etiquetado como `ClaudeLiveSmokeTest`. Los tests son para comprobar; el ejecutor tiene
argumentos, plan, reanudación y escribe informes, y no debe poder lanzarse por error con `-Dgroups`.

## Decisión 6: fases, confirmación y orden

- `--phase=pilot`: documentos con `pilot: true` (2). `--phase=full`: los 26. `--phase=report`: solo recalcula el informe.
- Sin `--confirm-spend`, `pilot` y `full` solo enseñan el plan: no llaman a la API ni escriben nada.
- `full` se niega si algún par de la piloto de ese mismo `--run` no tiene un intento definitivo `COMPLETED`. Así el usuario ha
  visto el coste real, y que los dos esquemas funcionan con los tres modelos, antes de la pasada completa.
- Para repetir una piloto que no salió bien se usa otro `--run`. Lo gastado en la anterior sigue contando para el tope, porque
  el gasto se suma en todas las ejecuciones (decisión 7).
- Piloto y completa comparten directorio. La completa salta los pares (documento, modelo) de la piloto: no se pagan dos veces.
- Orden documento a documento y, dentro de cada uno, Haiku, Sonnet y Opus. Si se para por el tope o por un corte, los tres
  modelos han visto casi los mismos documentos, y la comparación usa los conjuntos comunes (decisión 10).

## Decisión 7: estimación del coste y tope

Hay dos estimaciones, con fines distintos:

- **Esperada** (para el plan): con los tokens de referencia de la bitácora. Clasificación: entrada `1000 + ⌈min(c, 8000)/3⌉` y
  salida `100`. Extracción: entrada `2200 + ⌈c/3⌉` y salida `900 + 100 × líneas`, donde `c` es el número de caracteres del
  texto del documento (lo da el procesado previo del PDF, que es gratis) y `líneas` sale de la etiqueta. Los documentos no
  soportados solo cuentan la clasificación. Si ya hay intentos de un modelo, se calibra: factor = coste real de sus intentos
  terminados ÷ estimación de referencia de esos mismos documentos.
- **Peor caso** (para el tope): por documento y modelo, `(4000 + ⌈c/2⌉) × (precioEntradaClasif + precioEntradaModelo) / 10⁶
  + maxTokens × (precioSalidaClasif + precioSalidaModelo) / 10⁶`. Supone que la salida llega al máximo (16 000) y cuenta la
  extracción aunque la etiqueta diga `UNSUPPORTED`, porque el clasificador puede equivocarse. Antes de cada par
  (documento, modelo), si `gastado + peor caso > tope`, el ejecutor para sin llamar.

- **Gasto acumulado global:** la suma de todos los `<out>/*/attempts.jsonl` (por defecto `docs/evaluacion/*`), no solo de la ejecución actual, con el
  coste de las llamadas y el coste imputado. Un intento `Failed` sin metadatos de la llamada que falló (por `TIMEOUT`,
  `PROVIDER_UNAVAILABLE` o una respuesta ilegible; Anthropic puede haber cobrado lo generado) se imputa con el peor caso de esa llamada. Los 429, 401/403,
  `NOT_CONFIGURED` y `REQUEST_REJECTED` no se cobran y no imputan nada; si no, unas pocas interrupciones por 429 llevarían al
  tope sin haber gastado.
- `--max-usd` vale 4 por defecto y como mucho 4,50. El tope es un control con estimaciones, no una garantía: si la entrada
  real superara su estimación, el gasto podría pasarlo algo.

El peor caso de Opus es unos 0,35 USD por par, así que con el tope de 4 USD el ejecutor solo para si ya lleva más de
3,65 USD gastados, lejos de lo esperado.

## Decisión 8: registro de intentos, reanudación y fallos

- `docs/evaluacion/<id>/run.json`: la huella de la ejecución (versión y SHA-256 del manifiesto, modelos, modelo de
  clasificación, proveedor, `effort`, `max_tokens`, `max-retries`, `timeout`, versiones de prompt y `promptsSha256`).
  Reanudar con otra huella se rechaza.
- `docs/evaluacion/<id>/attempts.jsonl`: una línea por intento, añadida, vaciada al disco (`flush` y `force`) en cuanto llega.
  Si el proceso muere a mitad de escribir, la última línea puede quedar cortada: se ignora con un aviso. Una línea ilegible en
  medio indica un fichero dañado y se rechaza.
- Un intento es **definitivo** si el par (documento, modelo) ya tiene su resultado: `Completed`, `Rejected` o `Failed` por un
  motivo que depende del modelo (`TRUNCATED`, `REFUSED`, `EMPTY_RESPONSE`, `INVALID_RESPONSE`). Cuenta en las métricas como
  fallo del modelo.
- `RATE_LIMITED`, `PROVIDER_UNAVAILABLE` y `TIMEOUT` paran la ejecución (`INTERRUPTED`). `NOT_CONFIGURED`,
  `AUTHENTICATION_FAILED` y `REQUEST_REJECTED` la abortan (`ABORTED`) en cualquier etapa y fase. En los dos casos el intento se
  guarda como no definitivo: su coste cuenta para el tope y el par se repite al reanudar.
- **Por qué `REQUEST_REJECTED` aborta siempre.** `ClaudeErrorMapper` convierte en `REQUEST_REJECTED` cualquier 4xx salvo 401,
  403 y 429, incluido el 400 por saldo insuficiente o un esquema que la API no acepta. Ninguno de los dos es calidad del modelo:
  contarlo como resultado definitivo daría un informe falso. Abortar en el primero es más estricto que esperar a dos seguidos,
  y con este presupuesto es preferible parar y mirar.
- Si el pipeline lanza otra excepción o falla el registro, un `finally` guarda un intento no definitivo con las llamadas que
  ya se conozcan (si no hay ninguna, con el peor caso del par imputado) y la excepción se propaga.

## Decisión 9: comparación de campos

Cada campo se compara solo por su `value`. La página y la cita no puntúan aquí; su calidad se mide con `SIN_RESPALDO`.

| Clase de campo | Regla |
|---|---|
| Importes, cantidades, tipos, peso (`BigDecimal`) | `compareTo == 0` (`181.5` = `181.50`) |
| `packageCount` | igualdad de enteros |
| Fechas | igualdad de `LocalDate` |
| `taxId` | se normalizan los dos como en la extracción (mayúsculas, sin espacios, guiones ni puntos, sin prefijo `ES`) y se comparan |
| `currency` | igualdad tras pasar a mayúsculas |
| `receiptSignaturePresent` | igualdad (`true` o ausente) |
| Textos | NFC, sin espacios al principio ni al final, cada secuencia de espacios en blanco (incluidos saltos de línea, U+00A0 y U+202F) a un espacio, y sin distinguir mayúsculas (`Locale.ROOT`). Las tildes sí cuentan |
| `address`, `deliveryAddress` | como los textos, pero antes cada `,` pasa a ser un espacio (una dirección en dos líneas puede llegar con coma o con salto de línea) |

Resultado por campo: `CORRECTO` (iguales, incluido ausente frente a ausente), `OMITIDO` (se esperaba valor y llega ausente),
`INVENTADO` (se esperaba ausente y llega valor), `DISTINTO` (los dos tienen valor y no coinciden) o `SIN_EXTRACCION` (no hay
extracción del tipo esperado: fallo, clasificación errónea o sin texto). `INVENTADO` se cuenta aparte porque el proyecto
prohíbe inferir datos.

Las líneas y el desglose de IVA se comparan por posición, porque el esquema conserva el orden del documento.

## Decisión 10: métricas y conclusión automática

Porcentajes con un decimal (redondeo `HALF_UP`), latencias en milisegundos enteros, coste exacto en el JSON y con 4 decimales
en el Markdown. La latencia es la de la llamada de extracción; p90 por rango más cercano: el valor en la posición
`⌈0,9 × n⌉` de la lista ordenada.

**Conjuntos comunes.** Cada pipeline vuelve a clasificar, así que el mismo documento puede quedar mal clasificado con un
modelo y bien con otro. Un solo documento de una factura pesa unos 4 puntos de acierto, más que el umbral de la conclusión.
Por eso:

- **Conjunto común:** documentos con intento definitivo para los tres modelos. Sobre él se calculan la clasificación (que se
  informa aparte), los tokens de clasificación y el coste por documento.
- **Conjunto común de extracción:** los del conjunto común que los tres pipelines clasificaron bien. Un `Failed` en
  `EXTRACTION` no trae la clasificación, así que el ejecutor pasa un `ProgressListener` a `DocumentPipeline.process` y guarda
  en el intento el tipo de `ProcessingStep.Extraction`; si es `expectedType`, cuenta como bien clasificado y el documento
  sigue en el conjunto, con sus campos como `SIN_EXTRACCION` para ese modelo. Así los fallos de un modelo no desaparecen de
  sus métricas, y el pipeline no cambia. Sobre él se calculan el
  acierto por campo, las líneas, el desglose, las citas sin respaldo, el acuerdo con la decisión, los errores sembrados, la
  latencia y los tokens de extracción, y la conclusión.
- El informe da los dos recuentos (por ejemplo, `22 de 26` y `21 de 26`).

Estado observado para el acuerdo: el de la validación solo con resultado `EXTRACTED`; con `AMBIGUOUS` o `NO_TEXT` se usa el
propio resultado, para que una revisión por ambigüedad no cuente como acierto de un error sembrado.

Conclusión automática, sin juicios a mano: «mejor relación calidad/coste» es el modelo con menor coste por documento entre los
que quedan a 2,0 puntos o menos del mejor acierto global por campo. El informe la enseña junto a la tabla, y la lectura
humana se escribe aparte en la bitácora (tarea 9.4), para que regenerar el informe no la borre.

## Estimación de coste razonada

Supuestos (por modelo):

- 23 extracciones (los 3 no soportados no se extraen si se clasifican bien) y 26 clasificaciones.
- Entrada de extracción: unos 2 200 tokens fijos (prompt y esquema, deducido de los 2 380 medidos con una factura de 306
  caracteres) más unos 600 por página. Son 27 páginas extraídas: 23 × 2 200 + 27 × 600 ≈ **67 000 tokens**.
- Salida de extracción: unos 900 tokens de cabecera más unos 100 por línea (cada línea tiene 4 campos `{value, page, quote}`).
  Son 150 líneas: 23 × 900 + 150 × 100 ≈ **36 000 tokens**.
- Clasificación (siempre Haiku 5.5): 1 100 de entrada y 100 de salida por documento, 0,00016 USD.

| Concepto | Entrada × precio | Salida × precio | Total |
|---|---|---|---|
| Opus 5.5 (4 / 20) | 67 000 × 4 / 10⁶ = 0,268 | 36 000 × 20 / 10⁶ = 0,720 | **0,99 USD** |
| Sonnet 5.5 (2 / 10) | 67 000 × 2 / 10⁶ = 0,134 | 36 000 × 10 / 10⁶ = 0,360 | **0,49 USD** |
| Haiku 5.5 (0,10 / 0,50) | 67 000 × 0,10 / 10⁶ = 0,007 | 36 000 × 0,50 / 10⁶ = 0,018 | **0,025 USD** |
| Clasificación (3 × 26 llamadas) | | | **0,013 USD** |
| **Pasada completa (incluye la piloto)** | | | **≈ 1,52 USD** |

- **Piloto** (`inv-02` y `dn-01`, 1 página y 3-4 líneas cada uno): unos 5 600 tokens de entrada y 2 500 de salida por modelo:
  Opus 0,072, Sonnet 0,036, Haiku 0,002 y clasificación 0,001: **≈ 0,11 USD**. Ya está dentro de los 1,52, porque la pasada
  completa no repite esos pares.
- **Con un 50 % de margen** (salidas más largas de lo previsto, sobre todo en las facturas de 25 y 40 líneas): **≈ 2,3 USD**.
- **Techo previsto:** el tope por defecto, 4 USD, sumando todas las ejecuciones (máximo configurable 4,50). Queda margen hasta
  el presupuesto de 5 USD para la desviación de las estimaciones.
- Desarrollo y tests: 0 USD (ningún test llama al LLM).

## Riesgos

- **OCR de los escaneados.** Si Tesseract lee mal, las citas del modelo no aparecerán en el texto y saldrán `SIN_RESPALDO`.
  Es justo lo que se quiere medir, pero si el OCR no está instalado, los escaneados darían `NO_TEXT` y falsearían los
  resultados. Por eso el ejecutor se niega a gastar si algún escaneado no sale con origen `OCR`.
- **Dataset pequeño.** Con 26 documentos, una diferencia de pocos puntos entre modelos no es concluyente. El informe da los
  recuentos absolutos junto a los porcentajes.
- **Sesgo sintético.** Los PDF están limpios y siguen 3 maquetaciones; los documentos reales serán peores. El informe lo dice.
- **Reproducibilidad de los bytes entre versiones de Java o PDFBox.** La prueba de determinismo compara dos generaciones en la
  misma JVM. El SHA-256 del manifiesto solo protege la integridad al cargar (`DatasetReader` comprueba que los PDF del repositorio no han
  cambiado); la prueba «al día» compara el manifiesto sin `sha256`, las etiquetas y el texto de los no escaneados.
- **Tests de Spring en `com.docintel.evaluation.app`.** `@SpringBootTest` busca la `@SpringBootConfiguration` más cercana
  subiendo de paquete; en ese paquete encontraría `EvaluationApplication`. Sus tests arrancan el contexto con
  `SpringApplicationBuilder`, y los de la demo siguen fuera de ese paquete.
- **Precios.** El coste es estimado con los precios configurados, no la factura de Anthropic. El informe lo indica.
- **Esquema del albarán en real.** Nunca se ha enviado a la API. Si la API lo rechaza, la piloto lo detecta con un coste
  mínimo: `REQUEST_REJECTED` en `dn-01` aborta la piloto (`ABORTED`), y `full` se niega mientras la piloto no tenga los 6
  pares `COMPLETED`.
- **Saldo agotado.** Anthropic responde 400 y el adaptador lo convierte en `REQUEST_REJECTED`, que aborta la ejecución sin
  registrar un resultado definitivo.
