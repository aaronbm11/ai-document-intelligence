# Bitácora del proyecto

Notas de trabajo para redactar después el README y la documentación en GitHub. Recoge **qué se decidió, por qué
y cómo se trabajó**, en orden cronológico. No es documentación final: es la materia prima.

---

## 2026-11-30 · Punto de partida y acotación del alcance

**Origen.** Dos guías iniciales («AI Document Intelligence»): una aplicación que recibe PDF, extrae información
con un LLM y la convierte en datos estructurados y revisables. El objetivo es demostrar integración de LLM con
criterio de ingeniería (salida estructurada, evidencias, validación, evaluación), no hacer un CRUD con una llamada
a una API.

**Decisión: solo facturas y albaranes.**
- Motivo: con un dominio acotado se pueden definir esquemas precisos, reglas de validación reales (totales, IVA,
  NIF) y un dataset de evaluación manejable. «Cualquier PDF» no se puede evaluar con rigor.
- Todo lo demás se clasifica como `UNSUPPORTED` y no se extrae.
- Mensaje para el portfolio: un sistema **acotado y extensible**. Añadir un tipo nuevo consiste en añadir su
  esquema, su prompt, sus reglas y su dataset.

**Fuera de alcance:** otros tipos de documento, cloud/Kubernetes, microservicios, autenticación empresarial, CI/CD
avanzado y fine-tuning. Para la demo basta con Docker Compose en local.

## 2026-11-30 · Decisiones sobre el LLM

- **Un proveedor al empezar:** Anthropic (Claude). Más adelante se añadirá un segundo para la comparativa.
- **Interfaz propia (`DocumentExtractor`)** entre la lógica de negocio y el proveedor. La portabilidad la demuestra
  el diseño, no una librería concreta. El SDK de cada proveedor solo se usa dentro de su adaptador.
- **Salida estructurada** con un esquema JSON por tipo de documento. La API garantiza el formato, pero no que los
  datos sean correctos: por eso hay validación determinista en Java.
- **Evidencia por campo:** cada dato es `{ value, page, quote }`. Java comprueba que la cita aparece en esa página.
  Si no aparece, el dato queda *sin respaldo* y va a revisión.
  - Motivo técnico: la función de citas nativa de la API no se puede combinar con la salida estructurada, así que
    la evidencia va dentro del propio esquema.
- **Campo ausente = `null`.** El modelo nunca debe completar datos por intuición.
- **No se usa la «confianza» que declara el propio modelo:** las comprobaciones deterministas (cita, sumas, dígito
  de control del NIF) son más fiables.
- **Comparación de modelos:** primero dentro del mismo proveedor (Opus / Sonnet / Haiku), con mismos documentos,
  esquema y criterios. Se miden exactitud por campo, latencia y coste.
- **Coste orientativo:** una factura de 1–2 páginas son unos 3–5k tokens de entrada y ~1k de salida, lo que da
  céntimos por documento con el modelo grande y una fracción de céntimo con el pequeño.
- **Reproducibilidad:** en cada extracción se registran proveedor, modelo, versión de prompt, tokens, latencia y
  coste. Los prompts están versionados en ficheros.
- **Experimento previsto:** comparar el texto extraído con PDFBox/OCR frente a enviar el PDF nativo al modelo.

## 2026-11-30 · Forma de trabajo: OpenSpec + agentes

**Desarrollo guiado por especificaciones (OpenSpec 2.x).**
- No se escribe código sin un cambio aprobado.
- Cada cambio tiene propuesta, diseño, tareas y requisitos con escenarios DADO/CUANDO/ENTONCES.
- Al archivarlo, sus requisitos pasan a `openspec/specs/`, que describe el sistema tal como está.

**Cinco agentes con funciones separadas** (definidos en `.claude/agents/`):

| Agente | Función | ¿Puede editar? |
|---|---|---|
| spec-author | redacta el cambio | solo `openspec/` |
| spec-reviewer | revisa la spec antes de implementar | no |
| implementer | código y tests | sí |
| code-reviewer | revisa el código contra la spec | no |
| qa-evaluator | build, tests, trazabilidad y métricas | solo informes |

**Por qué así.**
- **Integridad:** nadie revisa su propio trabajo y los revisores no pueden editar.
- **Trazabilidad:** cada escenario de la spec tiene al menos un test que lo cita.
- **Control humano:** dos puntos de aprobación, la spec antes de implementar y el resultado antes de archivar.

**Detalle práctico.** El validador estricto de OpenSpec 2.2.0 solo reconoce las palabras clave en inglés. Por eso
las specs las escriben en los dos idiomas: `DEBE (MUST)`, `DADO (GIVEN)`…

**Repositorio:** GitHub, privado hasta terminar (`aaronbm11/ai-document-intelligence`). Una rama por cambio
(`change/<id>`). Commits con el email *noreply* de GitHub.

## 2026-11-30 · Cambio 1: `define-document-domain` (spec)

**Qué define (sin LLM real, sin PDF, sin UI, sin base de datos):**
- Clasificación `INVOICE` / `DELIVERY_NOTE` / `UNSUPPORTED`. Una clasificación ambigua va a revisión, y un documento
  no soportado nunca llega al extractor.
- Esquema de resultado de factura y de albarán con evidencia por campo.
- **Normalización:**
  - fechas `dd/MM/yyyy`, `d-M-yyyy`, `d.M.yyyy`, ISO y «27 de noviembre de 2026», todas a ISO-8601;
  - importes `"1.250,50"`, `"1 250"` o `"181,50 €"` a `BigDecimal`, sin deducir nunca la moneda; los casos
    ambiguos como `"1.250"` van a revisión;
  - NIF sin el prefijo `ES`.
- **Validación determinista:**
  - campos obligatorios;
  - suma de líneas = base imponible;
  - base + IVA − IRPF = total, con tolerancia de ±0,01;
  - cuota de cada tipo de IVA = base × %;
  - dígito de control de NIF/CIF/NIE;
  - vencimiento posterior o igual a la emisión;
  - respaldo de cada dato.
  - Cada hallazgo tiene severidad `ERROR` o `WARNING`. Basta un `ERROR` para que el resultado sea `NEEDS_REVIEW`.
- **Contrato `DocumentExtractor`** con un extractor falso para tests y metadatos opcionales de la llamada.

**Decisiones del usuario:**
- La base imponible es obligatoria. Sin ella no se puede comprobar el total.
- Firma de recepción del albarán: solo `true` (con cita, por ejemplo «Recibí conforme») o `null`. Nunca se deduce
  `false`, porque no hay texto que lo respalde.
- Se quita el prefijo `ES` del NIF. Los identificadores extranjeros van a revisión.
- Solo los `ERROR` mandan el documento a revisión. Los `WARNING` se muestran, pero no la bloquean.
- Albarán valorado: se compara la suma de líneas con el total tal cual. Riesgo pendiente de medir con el dataset:
  totales que incluyan IVA.
- Cantidad × precio = importe por línea queda fuera por ahora, porque los descuentos darían falsos errores.

**Proceso de revisión (merece la pena contarlo en el portfolio):**
- **Ronda 1, bloqueada:**
  - el diseño contradecía la spec en la página 0;
  - una regla era ambigua y podía duplicar avisos;
  - había tareas imposibles de completar en ese orden.
- **Ronda 2, aprobada,** con mejoras menores.
- **Ronda 3:** se aplican esas mejoras y se aprueba.
- El revisor recalculó con un script todos los dígitos de control y la aritmética de los ejemplos.
- Resultado: 41 requisitos y 149 escenarios en tres capacidades, y 24 tareas.

## 2026-11-30 · Cambio 1: implementación

- **Stack generado:** Spring Boot 4.2.0 (estable por defecto en start.spring.io) con Java 21, Maven wrapper y Jackson 3.
  Solo para tests: ArchUnit 1.5.1 y json-schema-validator 3.0.9. Sin web ni JPA todavía.
- **Resultado:** 24 de 24 tareas, **242 tests en verde** en modo offline y sin clave de API, que demuestra que
  ningún test llama a un LLM. Los 153 escenarios de la spec tienen cada uno un test que los cita.
- **ArchUnit** comprueba en cada build los límites entre módulos: por ejemplo, que la validación no use clases
  internas de la extracción.
- **Desviaciones respecto al diseño** (las juzga el code-reviewer):
  - firma común para todas las reglas de validación;
  - algunos tipos auxiliares que el diseño no nombraba;
  - el normalizador depende de Jackson.

### La interfaz `DocumentExtractor` (explicación)

**El problema.** La aplicación necesita «algo» que lea el texto de una factura y devuelva sus datos. Ese algo será
un LLM, pero no sabemos cuál: Claude, GPT, un modelo local… y queremos compararlos. Si la lógica de negocio llamara
directamente al SDK de Anthropic, cambiar de proveedor obligaría a tocar todo el código. Tampoco podríamos probar
nada sin pagar llamadas a la API.

**La solución: un contrato.** Una interfaz en Java es un contrato que dice *qué* se hace, no *cómo*:

```java
public interface DocumentExtractor {
    ExtractionResult extract(DocumentType type, Map<Integer, String> pageTexts);
}
```

Se lee así: «dame el tipo de documento y el texto de cada página, y te devuelvo el resultado normalizado». Quien
usa el extractor (`ExtractionService`) solo conoce este contrato y nunca sabe qué hay detrás:

```java
public ExtractionService(DocumentExtractor extractor) { ... }   // recibe "un extractor", el que sea
```

**Implementaciones (patrón adaptador / puertos y adaptadores):**

```
                    ┌──────────────────────────┐
 ExtractionService ─┤  DocumentExtractor       │  ← contrato (puerto)
                    └──────────┬───────────────┘
          ┌────────────────────┼─────────────────────┬────────────────────┐
  FakeDocumentExtractor   ClaudeExtractor        OpenAiExtractor      OllamaExtractor
  (tests, hoy)            (cambio futuro)        (futuro)             (futuro)
  respuesta grabada       SDK Anthropic          SDK OpenAI           modelo local
```

- **`FakeDocumentExtractor`** (ya existe, solo en tests): no llama a nadie. Devuelve una respuesta «grabada» desde
  un fichero JSON, la pasa por el normalizador real y cuenta cuántas veces se le llamó. Así un test puede comprobar,
  por ejemplo, que un documento `UNSUPPORTED` nunca llega al extractor (`invocationCount() == 0`).
- **`ClaudeExtractor`** (cambio futuro): convertirá el texto en un prompt, llamará a la API con el esquema JSON
  como salida estructurada y pasará la respuesta por **el mismo normalizador**. Es el único sitio donde se
  importará el SDK de Anthropic.
- Cambiar de proveedor o comparar varios consiste en pasar otra implementación al constructor. La lógica no cambia.

**Garantías comunes a todas las implementaciones:**
- `DocumentExtractor.checkRequest(...)` rechaza peticiones inválidas antes de gastar nada: tipo `UNSUPPORTED`, sin
  páginas o con página < 1.
- El resultado está tipado: `ExtractionResult` es una interfaz *sellada* (`sealed`) que solo puede ser
  `InvoiceExtraction` o `DeliveryNoteExtraction`. El compilador obliga a tratar los dos casos.
- Cada dato es `ExtractedField<T>(value, page, quote)`. Su constructor impide estados absurdos, como una cita sin
  valor o la página 0.
- `ExtractionMetadata` (proveedor, modelo, versión de prompt, tokens, latencia y coste) es opcional: el falso no
  la rellena y los adaptadores reales sí. Es la base de la comparativa de modelos.

**Por qué importa para el portfolio:** demuestra inversión de dependencias (el negocio no depende del proveedor),
testabilidad (242 tests sin coste) y que la comparación entre modelos está prevista en el diseño, no añadida a
última hora.

## 2026-11-30 · Cambio 1: revisión de código

**Veredicto del code-reviewer: APROBADO.**

**Qué verificó por su cuenta:**
- volvió a ejecutar los 242 tests;
- comprobó con un script que cada uno de los 153 escenarios tiene su test;
- muestreó tests y confirmó que comprueban de verdad lo que dice el escenario: conteos exactos de hallazgos,
  tolerancia, escala de `BigDecimal`;
- que no hay `double`/`float` en importes;
- que no hay ningún SDK de LLM;
- que ArchUnit protege los módulos;
- probó en jshell casos límite del parser.

**Mejoras que se corrigieron antes de QA:**
- un elemento corrupto dentro de una lista (por ejemplo, una línea que no es un objeto) se perdía sin dejar
  incidencia de formato;
- las fechas con espacio duro delante (habitual al copiar de un PDF) no se reconocían;
- `ExtractionService` no comprobaba que el extractor devolviera el tipo pedido;
- `Finding` admitía una severidad distinta de la de su código.

**Hueco de spec detectado (queda para un cambio futuro):** un texto vacío (`""`) cuenta como valor presente. Un LLM
suele responder así cuando no encuentra un dato, de modo que una factura sin número real podría acabar `VALID`.

## 2026-11-30 · Cambio 1: verificación de QA

**RESULTADO: OK.**
- Build desde cero con red y build sin red (sin clave de API): **249 tests, 0 fallos** en ambos.
- **Trazabilidad: 153 de 153 escenarios** tienen un test que los cita y que pasa:
  - classification: 14;
  - extraction-schema: 81;
  - field-validation: 58.
- Spring Boot 4.2.0 confirmada como última estable en start.spring.io.
- Informe completo en `openspec/changes/define-document-domain/qa-report.md` (se archiva con el cambio).

**Resumen del ciclo completo del cambio 1:**

| Paso | Resultado |
|---|---|
| Spec | 3 rondas de revisión |
| Implementación | 24 tareas |
| Revisión de código | aprobada, con 4 correcciones |
| QA | OK |

## 2026-11-30 · Cambio 1: archivado y pull request

- El usuario aprobó el resultado (paso 7).
- `openspec archive` llevó los 41 requisitos a `openspec/specs/`.
- PR #1 abierto contra `main`, con el resumen del proceso.
- Todavía no hay contenedores: este cambio es solo dominio y lógica, sin API ni base de datos. Docker Compose
  entrará con el cambio de persistencia/API.

**Próximos cambios candidatos:**
- texto en blanco como ausente;
- lectura de PDF (PDFBox/OCR);
- integración con Claude (`ClaudeExtractor`);
- API REST y persistencia (PostgreSQL + Docker Compose);
- frontend de revisión;
- dataset y evaluación.

## 2026-11-30 · Cambio 2: `treat-blank-text-as-absent`

**Problema.** Detectado en la revisión de código del cambio 1: un valor de texto vacío (`""`) contaba como dato
presente. Un LLM suele responder así cuando no encuentra algo, de modo que una factura sin número real podía quedar
`VALID`.

**Solución.**
- Un `value` vacío o formado solo por espacios (incluidos U+00A0, U+202F y tabuladores) se normaliza como **campo
  ausente**, sin incidencia de formato.
- Si el campo es obligatorio, la validación emite `CAMPO_OBLIGATORIO_AUSENTE` y el documento va a revisión.
- Un NIF en blanco desde el origen queda ausente. Uno que solo trae `"ES"` o `" - "` sigue siendo una incidencia de
  formato.

**Novedad respecto al cambio 1.** Es el primer cambio que **modifica requisitos ya existentes** (`MODIFIED` de
OpenSpec). El revisor comprobó con `diff` que ningún escenario vigente se perdía al copiarlos.

**Decisiones del usuario:**
- no recortar espacios exteriores de textos con contenido, para que quien revisa vea lo que devolvió el modelo;
- U+2007 y U+200B no cuentan como blanco;
- firma en blanco = ausente;
- marcadores tipo `"N/A"` quedan fuera: se abordarán con el prompt y se medirán con el dataset.

**Proceso:**

| Paso | Resultado |
|---|---|
| Spec | aprobada a la primera, con 5 mejoras menores |
| Implementación | 8 tareas; el cambio de producción son 3 líneas en el normalizador |
| Revisión de código | aprobada, con 3 mejoras: caracteres invisibles escritos como escapes en los tests, Javadoc y un test de apoyo |
| QA | OK: 280 tests; 29 de 29 escenarios del cambio y 153 de 153 vigentes en verde (sin regresiones) |

**Pendiente menor:** `AmountParserTest` (cambio 1) tiene espacios duros escritos tal cual, sin escapes. Conviene
unificar el criterio en algún cambio futuro.

## Pendiente de documentar

- [x] Explicación de la interfaz `DocumentExtractor` y del patrón de adaptadores.
- [ ] Resultado de la revisión de código y QA del cambio 1.
- [ ] Diagrama de arquitectura (módulos y flujo de procesamiento).
