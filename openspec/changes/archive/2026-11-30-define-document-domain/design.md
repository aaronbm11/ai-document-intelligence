# Design: define-document-domain

## Context

No hay código: este cambio crea `backend/` y en él el dominio y los contratos. Motivación y alcance en
`proposal.md`; el comportamiento exigido está en `specs/document-classification`, `specs/extraction-schema` y
`specs/field-validation`. Restricciones de `CLAUDE.md` que dan forma al diseño: monolito modular con paquetes por
módulo, la lógica de negocio sin SDK de LLM, `record` inmutables, servicios testeables sin Spring, importes en
`BigDecimal` y tests que nunca llaman a un LLM real.

## Goals / Non-Goals

**Goals:**

- Un modelo de dominio en Java puro (sin Spring ni SDK) que los cambios siguientes reutilicen tal cual.
- Separar con claridad la **salida bruta** (lo que devolverá el LLM, texto literal) del **resultado normalizado**
  (tipos Java), y que ambos estén descritos por un contrato verificable.
- Reglas de validación pequeñas, independientes y probables una a una.

**Non-Goals:**

- Elegir el proveedor de LLM, escribir prompts o preparar la salida estructurada concreta de un proveedor.
- Persistir estados de documento; aquí las decisiones son valores de retorno.
- Construir el clasificador real; solo su resultado y el enrutado.

## Decisions

### 1. Proyecto y paquetes

- Proyecto Maven con wrapper en `backend/`, Java 21, Spring Boot en la última versión estable compatible con Java 21
  (se comprueba en start.spring.io al implementar; no se fija aquí un número). Solo `spring-boot-starter`,
  `spring-boot-starter-json` (Jackson) y `spring-boot-starter-test`. Sin `web` ni `data-jpa`.
- Paquete base provisional `com.docintel` (ver preguntas abiertas). Un subpaquete por módulo: `document`,
  `processing`, `extraction`, `validation`, `review`, `evaluation`. En este cambio solo `extraction` y `validation`
  tienen código; el resto queda con un `package-info.java` que documenta su responsabilidad.
- API pública de cada módulo en la raíz del paquete; implementación en `<módulo>.internal`. Una regla de ArchUnit
  impide que un módulo use el `internal` de otro y que algo fuera de `extraction.adapter..` dependa de
  `com.anthropic..`.
- *Alternativa descartada:* módulos Maven separados. Añade ceremonia de build sin aportar nada en una demo local;
  ArchUnit da el mismo aislamiento con menos coste.

### 2. Dónde vive cada tipo

- `extraction` (API): `DocumentType`, `ClassificationResult`, `RoutingDecision`, `ExtractedField<T>`,
  `InvoiceExtraction`, `DeliveryNoteExtraction` (y sus `record` anidados de parte, línea e impuesto),
  `FormatIssue`, `DocumentExtractor` y el servicio que aplica el enrutado (`ExtractionService`).
- `extraction.internal`: el normalizador de salida bruta (`RawExtractionNormalizer`) y los parsers de fecha,
  importe, porcentaje, moneda e identificador fiscal.
- `validation` (API): `ValidationReport` (decisión + hallazgos), `Finding`, `Severity`, `FindingCode` y los
  validadores de factura y albarán. `validation.internal`: una clase por regla (`ValidationRule`) y el comprobador de
  NIF/CIF/NIE.
- `validation` depende de la API de `extraction`; nunca al revés. `DocumentType` vive en `extraction` porque es
  quien lo produce; si más adelante `document` lo necesita, lo usa desde ahí.

### 3. Campo extraído y salida bruta frente a resultado normalizado

- `ExtractedField<T>(T value, Integer page, String quote)` con las invariantes en el constructor compacto
  (valor nulo ⇒ página y cita nulas; página ≥ 1 si no es nula). `ExtractedField.absent()` para el campo ausente.
- La **salida bruta** guarda los valores como texto tal y como aparecen en el documento (`"1.250,50"`,
  `"27/11/2026"`). El LLM solo copia; la interpretación (formato de fecha, separadores, moneda) la hace Java de forma
  determinista y probada. Además, la cita queda alineada con el texto del documento.
- El **resultado normalizado** usa `String`, `LocalDate`, `BigDecimal`, `Integer` y `Boolean`. Si un valor bruto no
  se puede normalizar, el campo queda ausente y se añade un `FormatIssue(path, rawValue, page, quote)` a la lista del
  resultado; la validación lo convierte en `FORMATO_INVALIDO`.
- Evidencia bruta: un campo bruto con valor `null` se normaliza como ausente aunque traiga página o cita (no hay
  dato que respaldar). Un campo con valor y `page` < 1 queda ausente con incidencia de formato, en vez de romper la
  normalización al construir `ExtractedField`.
- *Alternativa descartada:* pedir al LLM valores ya normalizados (número JSON, fecha ISO). Mueve decisiones
  ambiguas al modelo, donde no son deterministas ni auditables.
- *Alternativa descartada:* lanzar una excepción ante el primer valor mal formado. Se perderían el resto de campos
  y la revisión humana tendría menos información.

### 4. Esquemas JSON

- `backend/src/main/resources/schemas/invoice.schema.json` y `.../schemas/delivery-note.schema.json`, draft
  2020-12. Un `$defs/field` (valor texto o `null`) y un `$defs/affirmativeField` (valor `enum: [true, null]`, para
  `receiptSignaturePresent`) reutilizados; `page` es `type: [integer, null]` con `minimum: 1`; todos los objetos con
  `additionalProperties: false` y todas las propiedades en `required` (lo ausente se expresa con `null`, no
  omitiendo la clave). Esta forma estricta es la que suelen exigir las salidas estructuradas de los proveedores.
- Validador en tests: `com.networknt:json-schema-validator` (scope `test`; versión estable vigente, verificar al
  implementar). En producción no hace falta todavía.
- Un test de alineación recorre las rutas hoja del esquema y las compara con las del resultado normalizado (por
  reflexión sobre los `record`), para que el esquema y el modelo no se desincronicen.

### 5. Normalización de importes

Algoritmo determinista. Paso previo, antes de analizar separadores: (a) quitar espacios exteriores; (b) quitar,
delante o detrás, el símbolo `€` o un código ISO 4217 válido (`EUR`, `USD`…), sin deducir moneda de ellos; (c) volver
a quitar espacios exteriores (así `"181,50 EUR"` queda en `"181,50"` y no deja un espacio final que se tomaría por
separador de miles). Después:

1. Signo `-` opcional al principio; el resto solo puede contener cifras, `.`, `,` y espacios (espacio normal,
   U+00A0 y U+202F). Cualquier otro carácter produce incidencia de formato (`"181,50 aprox."`).
2. El espacio interior siempre es separador de miles. Si aparecen `.` y `,`, el que aparece último es el separador
   decimal y el otro el de miles. Solo puede haber un tipo de separador de miles (`"1 250.000,00"` es incidencia).
3. Si, sin contar el espacio, solo aparece un tipo de separador y lo hace más de una vez, es de miles.
4. Si aparece una sola vez: es decimal salvo que le sigan exactamente 3 cifras y la parte entera tenga de 1 a 3
   cifras y no sea `0`; en ese caso es **ambiguo** (`"1.250"`, `"1,250"`) y produce incidencia de formato.
   Con espacios como miles, el único `.` o `,` restante se trata con esta misma regla sobre la parte entera completa
   (`"1 250,500"` → parte entera `1250`, de 4 cifras → decimal).
5. Los grupos de miles, también los separados por espacios, deben tener exactamente 3 cifras (el primero, de 1 a
   3); si no, incidencia de formato (`"12 50,00"`, `"1.25,50"`).
6. Se construye `new BigDecimal(String)` con la cadena canónica; nunca se pasa por `double`.

*Alternativa descartada:* asumir siempre convención española (`.` miles, `,` decimal). Interpretaría mal
`"1250.50"`, muy habitual en documentos generados por software. Mandar el caso ambiguo a revisión cumple la regla de
no aceptar datos dudosos en silencio.

### 6. Fechas, porcentajes, moneda e identificadores fiscales

- Fechas: patrones `d/M/uuuu`, `d-M-uuuu`, `d.M.uuuu`, `uuuu-MM-dd` y `d 'de' MMMM 'de' uuuu` con meses en español
  (tabla propia de los 12 nombres, comparada sin distinguir mayúsculas; no se depende de los datos de locale de la
  JVM), todos con `ResolverStyle.STRICT`, que rechaza `31/02/2026`. Siempre día antes que mes. Meses en otros
  idiomas producen incidencia de formato.
- Porcentajes: se quita `%` y espacios y se reutiliza el parser de importes.
- Moneda: `java.util.Currency.getInstance(code.toUpperCase(Locale.ROOT))` para validar el código; `€` → `EUR`.
- Firma de recepción: `true` → `true`; `null` → ausente; `false` → ausente con incidencia de formato. No se acepta
  `false` porque la ausencia de firma no se puede respaldar con una cita y sería un dato inferido.
- Identificador fiscal: mayúsculas, sin espacios, guiones ni puntos y, después, sin el prefijo `ES` si lo lleva
  (`"ESB12345674"` → `"B12345674"`). Otros prefijos de país se conservan y la validación los rechaza. El dígito de
  control se comprueba en `validation`:
  - DNI: letra `TRWAGMYFPDXBNJZSQVHLCKE[n mod 23]`.
  - NIE: `X`/`Y`/`Z` → `0`/`1`/`2` y después igual que el DNI.
  - CIF: letra inicial en `ABCDEFGHJNPQRSUVW`; suma de posiciones pares más dígitos de `2×` las impares; control =
    `(10 − suma mod 10) mod 10`. `A, B, E, H` exigen dígito; `N, P, Q, R, S, W` exigen letra `JABCDEFGHI[control]`;
    el resto admite ambos.
  - Ejemplos comprobados: `B12345674`, `A87654323`, `Q2826000H`, `J12345674`, `J1234567D`, `12345678Z`,
    `X1234567L` son válidos; `B12345678`, `Q28260008`, `I12345674` y `12345678A` no.

### 7. Clasificación y enrutado

- `ClassificationResult(List<DocumentType> candidates, String reason)`: lista no vacía y sin duplicados; `reason`
  obligatorio y no en blanco, porque es lo único que verá quien revise una clasificación ambigua.
  `resolvedType()` devuelve `Optional` vacío si hay más de un candidato.
- `RoutingDecision` es una interfaz sellada: `Extract(DocumentType)`, `Unsupported(reason)`,
  `NeedsReview(candidates, reason)`. El `switch` exhaustivo de Java 21 obliga a tratar los tres casos.
- `ExtractionService.process(classification, pageTexts)` decide el enrutado y solo llama a
  `DocumentExtractor.extract(type, pageTexts)` con `Extract`.
- *Alternativa descartada:* una confianza numérica con umbral. Exigiría inventar un umbral sin datos; la lista de
  candidatos es determinista y se puede revisar con el dataset en un cambio posterior.

### 8. Contrato del extractor y extractor falso

- `DocumentExtractor`: `ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts)`, donde
  `ExtractionResult` es una interfaz sellada que implementan `InvoiceExtraction` y `DeliveryNoteExtraction`. Las
  precondiciones (tipo distinto de `UNSUPPORTED`, mapa no vacío, claves ≥ 1) se comprueban en un método estático
  compartido para que cualquier adaptador futuro las cumpla igual.
- Cada resultado lleva `Optional<ExtractionMetadata>`: `ExtractionMetadata(String provider, String model,
  String promptVersion, long inputTokens, long outputTokens, long latencyMillis, BigDecimal estimatedCostUsd)`, con
  validación en el constructor (proveedor, modelo y versión de prompt no nulos ni en blanco, números ≥ 0, coste
  anulable pero ≥ 0 si consta). El extractor falso
  devuelve `Optional.empty()`; el adaptador real lo rellenará. Se reserva ahora para no tener que modificar el
  contrato (y la spec) cuando llegue el adaptador.
- `FakeDocumentExtractor` en `src/test/java`: se configura con un fichero de salida bruta
  (`src/test/resources/fixtures/raw/*.json`), lo pasa por el normalizador real y cuenta sus invocaciones. Así los
  tests ejercitan la misma normalización que usará el adaptador real.

### 9. Validación

- Cada regla implementa `List<Finding> apply(<resultado>, Map<Integer,String> pageTexts)`. El validador de cada
  tipo ejecuta todas sus reglas en un orden fijo y concatena los hallazgos; la decisión es `NEEDS_REVIEW` si hay
  algún `ERROR`.
- Las reglas se ejecutan en dos fases: primero obligatorios y `FORMATO_INVALIDO`, que dejan un conjunto de rutas ya
  señaladas; después las de coherencia, que reciben ese conjunto. Cada regla de coherencia declara su lista ordenada
  de entradas (orden fijado en el escenario «Orden de entradas de cada regla» de `field-validation`); si falta
  alguna, emite como mucho un `REGLA_NO_EVALUABLE` en la primera ausente que no esté ya señalada, y no evalúa la
  coherencia.
- Deduplicación: el validador elimina los hallazgos repetidos con el mismo código y la misma ruta, conservando el
  primero en el orden de ejecución. Caso típico: con `taxBreakdown[0].amount` ausente, la regla de cuota y la del
  total avisan en la misma ruta y queda un único `REGLA_NO_EVALUABLE`. Así cada causa produce un único hallazgo.
- `withholding.amount` solo es entrada de la regla del total si `withholding.base` o `withholding.rate` tienen
  valor; una retención totalmente vacía cuenta como 0.
- Tolerancia: `diferencia.abs().compareTo(new BigDecimal("0.01")) <= 0`. Nunca `equals` en `BigDecimal`, que
  compara la escala.
- Respaldo: normalización `s.replaceAll("[\\s\\u00A0\\u202F]+", " ").strip().toLowerCase(Locale.ROOT)` en la cita y en
  el texto de la página, y `contains`. Las rutas de campo se generan a la vez que se recorre el resultado, con el
  mismo formato que las del esquema (`lines[0].amount`).

## Risks / Trade-offs

- [Los importes ambiguos como `"1.250"` irán a revisión aunque casi siempre signifiquen 1250] → Se acepta: es
  coherente con no aceptar datos dudosos. Se medirá su frecuencia con el dataset y, si molesta, se propondrá un
  cambio que use el contexto del documento.
- [Facturas que redondean cada línea pueden descuadrar la suma en más de 0,01 cuando hay muchas líneas] → La
  tolerancia es la que se ha pedido; el caso acabaría en revisión, no aceptado en silencio.
- [`receiptSignaturePresent` es una característica visual: el texto rara vez tendrá una cita que la respalde] →
  Decisión del usuario: solo `true` con cita (p. ej. «Recibí conforme») o ausente; `false` se convierte en incidencia
  de formato. Un `true` sin cita irá a revisión por `SIN_RESPALDO`.
- [El total de un albarán valorado puede incluir IVA y no cuadrar con la suma de líneas] → Se compara la suma de
  líneas con el total tal cual; si el total incluye IVA, el albarán irá a revisión. Se medirá con el dataset cuántos
  albaranes valorados caen aquí y, si son muchos, se propondrá un cambio con desglose de impuestos en el albarán.
- [La cita se comprueba contra la página, pero no se comprueba que el valor coincida con la cita] → Fuera de este
  cambio; se puede añadir una regla más adelante.
- [Los proveedores de LLM solo admiten un subconjunto de JSON Schema en salida estructurada] → Esquemas sin
  `oneOf`, `if/then` ni formatos; solo `type`, `properties`, `required`, `additionalProperties`, `items`, `$defs`,
  `$ref`, `minimum` (para `page` ≥ 1) y `enum` (para `receiptSignaturePresent`). Si el proveedor no admite `minimum`
  o `enum`, su adaptador podrá quitarlos en su propio cambio: la normalización en Java vuelve a comprobar `page` ≥ 1
  y convierte `false` en incidencia, así que el contrato no se debilita.

## Open Questions

- Paquete base Java y `groupId` (se propone `com.docintel`). Se puede cambiar sin tocar specs ni tareas.
