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

## 2026-11-30 · Cambio 3: `add-pdf-text-extraction` (spec)

**Objetivo.** Convertir un PDF en el texto por página que ya espera `DocumentExtractor`. Nuevo módulo `processing`.
Por decisión del usuario, PDFBox y OCR van en un solo cambio.

**Diseño:**
- **Validación del fichero** antes de gastar recursos:
  - firma `%PDF-` en los primeros bytes (no se mira la extensión);
  - 10 MiB y 50 páginas como máximo;
  - cifrado con contraseña de usuario o fichero ilegible se rechazan, con códigos tipados (`NOT_A_PDF`,
    `TOO_LARGE`, `ENCRYPTED`…) para la futura API.
- **Texto nativo** con PDFBox. Las páginas con menos de 10 caracteres no blancos se consideran escaneadas y van al
  OCR.
- **OCR tras el puerto `OcrEngine`** (mismo patrón que `DocumentExtractor`), con el adaptador Tesseract por línea de
  comandos. Se eligió la CLI frente a tess4j por portabilidad a Docker, aislamiento y facilidad para depurar. El
  adaptador:
  - no usa shell;
  - trabaja con temporales de nombre aleatorio y permisos 0600, que borra al terminar;
  - corta por tiempo máximo matando también los procesos hijos;
  - arranca con un **entorno mínimo**, para que las claves de API no lleguen al proceso hijo.
- **Protección de memoria.** Un PDF pequeño puede declarar una página gigante. Antes de renderizar se calcula el
  tamaño:
  - si pasa de 40 megapíxeles, se baja el DPI (mínimo 150);
  - si ni así cabe, la página queda vacía con el aviso `OCR_PAGE_TOO_LARGE`;
  - el DPI efectivo se guarda por página.
- **Origen del texto por página:** `NATIVE`, `OCR` o `EMPTY`. Un fallo de OCR deja la página vacía con un aviso,
  pero no detiene el resto del documento.
- **Soporte JBIG2** (compresión habitual en escáneres). JPEG 2000 queda aplazado por su licencia.
- **Tests:**
  - los PDF se generan dentro de los tests, sin datos reales;
  - el OCR falso se usa en los unitarios;
  - los tests con Tesseract real (`@Tag("ocr")`) quedan fuera del build por defecto y se ejecutan con `-Pocr`.

**Decisiones del usuario:**
- un PDF con solo contraseña de propietario se procesa;
- umbral de 10 caracteres;
- un documento sin texto da aviso, no rechazo, y **la orquestación futura no debe llamar al LLM si todas las
  páginas están vacías**;
- códigos de error en inglés;
- bajar el DPI no genera aviso;
- DPI configurable entre 150 y 600.

**Revisión: 4 rondas.**
- **Ronda 1** con 4 bloqueos:
  - el OCR no recibía el número de página, así que no se podía probar;
  - había tareas desordenadas;
  - existía el riesgo de quedarse sin memoria con páginas gigantes;
  - un escenario solo era reproducible sin Tesseract.
- Al fallar también la ronda 2, se paró y se preguntó al usuario, como manda el flujo. El usuario aprobó continuar.
- **Rondas 2 a 4:** solo fallos de orden de tareas (crear un falso antes que la interfaz que implementa).

**Lección aprendida.** El orden de las tareas es lo que más rondas ha costado. A partir de ahora, al pedir cambios
en las tareas, se pide también recorrerlas todas para comprobar que ninguna usa algo que todavía no existe.

**Resultado:** 21 requisitos y 61 escenarios.

## 2026-11-30 · Cambio 3: implementación y revisión de código

**Implementación:**
- 17 tareas, con PDFBox 3.0.8 y jbig2-imageio 3.0.5.
- 377 tests al terminar.
- El test con Tesseract real dibuja una página con `181,50` y Tesseract lo reconoce.
- La sesión se interrumpió a mitad de la implementación. El agente retomó el trabajo desde lo guardado en disco
  (9 de 17 tareas) sin perder nada.

**Revisión de código: primera vuelta con CAMBIOS REQUERIDOS, por un fallo de seguridad real.**
- El PNG temporal que se pasa a Tesseract se creaba con permisos privados (`600`). Después, `ImageIO.write(…, File)`
  **lo borraba y lo recreaba con los permisos del umask** (`664`). Mientras duraba el OCR, otra cuenta del equipo
  podía leer la imagen de la factura.
- El revisor no se quedó en la sospecha: lo demostró con un programa aparte (cambiaban el inodo y los permisos).
- **Corrección:** escribir sobre el fichero existente (`Files.newOutputStream` + `MemoryCacheImageOutputStream`) y
  añadir un test que comprueba `stat %a = 600` en los tres temporales.
- Tanto el implementer como el revisor hicieron la **comprobación inversa**: con el código antiguo, el test falla.
- **Lección:** que un test pase no basta. Hay que comprobar que fallaría si el fallo existiera.

**Otras mejoras de la revisión:**
- El test del entorno del proceso hijo pasó a exigir la lista exacta de variables. Antes no habría detectado que
  faltara `environment().clear()`.
- Lectura acotada de la salida de Tesseract. Si stdout pasa de 1 MiB, la página se marca como fallo; no se trunca,
  para que un texto cortado no pase como OCR válido.
- Test de la rama «texto nativo no extraíble».
- Caracteres invisibles escritos como escapes.
- `jbig2-imageio` con scope `runtime`.

**Resultado tras las correcciones:** 382 tests (383 con `-Pocr`). Segunda revisión APROBADA.

**QA: OK.**
- Builds:
  - con red y con un repositorio Maven vacío: PDFBox y JBIG2 se descargan desde cero;
  - sin red: 382 tests;
  - con `-Pocr`: 383 tests.
- Trazabilidad:
  - 61 de 61 escenarios del cambio en verde (uno de ellos solo con OCR real);
  - 171 de 171 escenarios vigentes en verde, sin regresiones.
- Sin PDF en el repositorio y sin temporales `ocr-*` en `/tmp` tras los builds.
- El camino real completo, PDF escaneado → PDFBox → Tesseract → texto «181,50», está cubierto por un test.

**Pendiente menor:** quedan caracteres invisibles literales en ficheros del cambio 1 (`Spaces`, `AmountParser` y dos
tests). Unificarlo en un cambio de limpieza.

## 2026-12-01 · Cambio 4: `add-claude-extractor` (spec)

Es el primer adaptador real del puerto `DocumentExtractor`: `ClaudeDocumentExtractor`, en
`extraction.adapter.claude`, con el SDK oficial `anthropic-java`.

**Cómo funciona una extracción**
1. Se recibe el tipo de documento y el texto de cada página.
2. Se carga el prompt versionado (`prompts/invoice/v1.md`). Este prompt pide `null` cuando falta un dato, prohíbe
   inferir y exige citas literales.
3. El texto del documento va delimitado con `<document>` y `<page number="N">`, y se trata como dato no confiable.
   Si el propio texto trae esas etiquetas, su `<` se neutraliza para que no pueda cerrar el bloque.
4. Se envía a la API una **salida estructurada** con un esquema JSON derivado en memoria de
   `schemas/*.schema.json`. No hay una segunda copia del esquema.
5. La respuesta se valida en Java y pasa por el normalizador y las validaciones de siempre, incluida la
   comprobación de citas.
6. Se registran proveedor, modelo (el que devuelve la API), versión del prompt, tokens, latencia y coste
   (`BigDecimal`).

**Parámetros:** Claude Opus 5.5 con `effort: low`. En este modelo el pensamiento no se puede desactivar: se regula
con el esfuerzo, que por defecto es `medium`. `max_tokens` es 16000. El modelo y los precios son configurables, de
cara a comparar modelos más adelante.

**Decisiones del usuario (todas siguen la recomendación del autor):**
1. **Rechazo del modelo:** se trata como el fallo `REFUSED`, no reintentable, y el documento va a revisión. No se
   usa el fallback de servidor: está en beta, sin API Java documentada, y cambiaría el modelo que responde, lo que
   estorba en la comparación de modelos.
2. **Fallos:** se lanza la excepción tipada `ExtractionFailedException`, con 10 motivos, cada uno marcado como
   reintentable o no. La interfaz del puerto no cambia. Ninguna excepción del SDK sale del adaptador.
3. **Prueba real:** se incluye un test real opcional (`@Tag("llm")`, perfil `-Pllm`). Queda excluido por defecto y
   solo se ejecuta con confirmación, porque cuesta dinero.
4. **Sin clave de API:** la aplicación arranca igual y el extractor falla con `NOT_CONFIGURED` sin hacer ninguna
   llamada.

**Aislamiento:** el SDK usa Jackson 2 y el proyecto usa Jackson 3. Las dos dependencias quedan confinadas al
adaptador mediante reglas ArchUnit.

**Tests:** usan un servidor HTTP falso (el `HttpServer` del JDK) con respuestas sintéticas, y también comprueban el
cuerpo de la petición enviada.

**Revisión de la spec: 3 rondas.**
1. **Primera ronda.** La regla «un fallo lleva metadatos si hubo respuesta del proveedor» chocaba con los
   escenarios: un 429 o un cuerpo corrupto son respuestas, pero no traen consumo de tokens. Se precisó la regla:
   solo llevan metadatos los fallos con un mensaje interpretable que incluya `usage`, como una respuesta truncada o
   rechazada, que sí se cobran.
   - Mejoras incorporadas en esta ronda:
     - requisito «Registro sin datos del documento»;
     - `getCause()` nulo en todas las excepciones;
     - valores límite de la configuración;
     - fusión de precios campo a campo.
2. **Segunda ronda.** La lista cerrada de lo que se puede registrar no incluía el mensaje de error de la API, que el
   diseño sí usaba. Tras dos rondas bloqueadas, la regla del proyecto obliga a preguntar al usuario.
   - **Decisión del usuario:** incluir el mensaje de la API, recortado a 300 caracteres. Es más útil para depurar y
     describe la petición, no el contenido de la factura.
3. **Tercera ronda.** Aprobada.

**Resultado:** 19 requisitos, 77 escenarios y 18 tareas.

## 2026-12-01 · Cambio 4: implementación, revisión y QA

**Implementación:** SDK `anthropic-java` 3.15.0, la última estable, no la 3.3.0 de la documentación. Trae Jackson
2.21 y OkHttp 4.12, y no hay conflictos con Spring Boot 4.2 ni con Jackson 3. Al final quedaron 523 tests.
- **Hallazgo del SDK:** en la versión 3.x, `apiKey()` envía `Authorization: Bearer`. Se fuerza `X-Api-Key` y el SDK
  deja de añadir la cabecera Bearer; el revisor lo comprobó con `javap`.

**Revisión de código. Primera vuelta: CAMBIOS REQUERIDOS**, por otro fallo de seguridad real.
- Una clave con un carácter de control (por ejemplo, un `.env` guardado con CRLF) hacía que OkHttp lanzara
  `IllegalArgumentException("Unexpected char 0x0d … in X-Api-Key value: <clave>")`. OkHttp solo oculta el valor de
  `Authorization`, `Cookie` y unas pocas cabeceras más. El adaptador copiaba ese mensaje en el WARN: **la clave
  completa acababa en el log**. El revisor lo reprodujo con una clave falsa.
- **Corrección en dos capas:**
  - la configuración rechaza las claves que no sean ASCII visible, sin mostrarlas;
  - toda salida externa pasa por un enmascarado que sustituye la clave por `***`.
- **Otras mejoras de esa vuelta:**
  - el nombre del campo obligatorio que falta aparece en el error;
  - los nombres de propiedad desconocidos no se copian al log;
  - `base-url` con credenciales no aparece en los mensajes;
  - `effort` solo admite valores exactos;
  - tests de varios bloques `text` y de `redacted_thinking`.
- **Resultado:** 539 tests y segunda vuelta APROBADA.
- **Lección:** las librerías de terceros también escriben datos sensibles en sus mensajes de error. Hay que
  enmascarar en la frontera, no fiarse de ellas.

**QA: OK.**
- Builds: el normal da 539 tests y el de `-Pocr` da 540.
- Escenarios: 77 de 77 del cambio, y en regresión 232 de 232.
- **Primera llamada real a Claude**, autorizada por el usuario: extracción de la factura sintética `F-2026/001`.

  | Modelo | Tokens de entrada | Tokens de salida | Latencia | Coste |
  |---|---|---|---|---|
  | `claude-opus-5-5`, `effort low` | 2380 | 1083 | 17,8 s | **0,031 USD** |

- La API **aceptó el esquema derivado**: el riesgo del límite de 16 uniones no se materializó para la factura. El
  esquema del albarán todavía no se ha probado en real; queda para el cambio de evaluación.
- La sesión se cortó por el límite de uso justo después de la llamada. El orquestador comprobó en los informes de
  surefire que ya se había hecho, y no la repitió.

## 2026-12-02 · Cambio 5: `add-document-pipeline-api` (spec)

Es el flujo completo: PDF → texto (PDFBox/OCR) → **clasificación con Claude** → extracción → validación → JSON.
Se expone con `POST /api/documents` (multipart) y la respuesta es síncrona, sin persistencia todavía.

**Diseño:**
- **Clasificador:** puerto `DocumentClassifier` y adaptador `ClaudeDocumentClassifier`, que reutiliza el cliente,
  los errores y el coste del extractor. Usa un esquema pequeño (`candidates` y `reason`) y el prompt
  `prompts/classification/v1.md`. Para clasificar basta un extracto del documento: las 2 primeras páginas con
  texto, con un máximo de 4 000 caracteres por página.
- **Pipeline:** `DocumentPipeline` en el módulo `document`, sin Spring. Tiene tres salidas: `Rejected`, `Failed`
  (con etapa y motivo) y `Completed`. Si no hay texto, no se llama al LLM. Acumula tokens, latencia y coste.
- **API:** el JSON de respuesta lleva los importes como cadena para no perder precisión. Los errores siguen RFC
  9457 (Problem Details), con `type` `urn:docintel:problem:<slug>`. Un documento no soportado, ambiguo o sin
  texto devuelve un **200 con su estado**: no es un error HTTP.

**Decisiones del usuario:**
1. **Clasificar en este mismo cambio**, con Claude, para que la aplicación funcione de principio a fin.
2. **Sin persistencia:** la respuesta es directa. PostgreSQL llegará en el siguiente cambio.
3. **Sin confianza numérica en la clasificación.** La que declara un LLM está mal calibrada: un «0,9» generado no
   es una probabilidad medida, y el umbral habría que inventarlo. La duda se sigue expresando con varios
   candidatos, que mandan el documento a `NEEDS_REVIEW`. Se podrá medir en la evaluación y añadirla después con
   un umbral basado en datos.
4. **Haiku 5.5 para clasificar** (unos 0,0002 $ frente a 0,009 $ con Opus). Elegir entre tres tipos es sencillo y,
   si duda, el documento va a revisión.
5. **Códigos HTTP:**
   - 415 si la petición no es multipart;
   - 400 si el multipart está roto;
   - 422 si el fichero no es un PDF procesable;
   - 413 si es demasiado grande;
   - 502, 503 o 504 si falla el proveedor, con `Retry-After` cuando se puede reintentar.
6. **Protección de coste en la demo,** ya que no hay autenticación: el servidor solo escucha en `127.0.0.1` y el
   `detail` de los errores del proveedor es un texto fijo; el detalle real solo va al log.

**Petición del usuario: soporte de castellano e inglés**, en los mensajes de la API y en el frontend. Se decide
hacerlo en un **cambio propio, después del cambio 5**:
- la API usará `Accept-Language` y ficheros de mensajes es/en;
- el frontend nacerá ya con las traducciones es/en en su propio cambio.

Para no tener que reescribir nada después, el cambio 5 define ya cada texto de error con una **clave de mensaje
estable**.

**Revisión de la spec: 2 rondas.**
1. **Ronda 1: bloqueada por dos motivos.**
   - **Fuga de detalles internos.** El `detail` de un PDF ilegible copiaba el mensaje del lector, que incluye el
     nombre de la excepción («… IOException»). Los tests solo comprobaban que no estuviera vacío, así que la fuga
     habría pasado. Se cambia por textos fijos para cada rechazo.
   - **Un test que no probaba lo que decía.** MockMvc no analiza el cuerpo multipart, así que el test de «multipart
     mal formado» habría pasado por otro camino. Con Tomcat real, la `MultipartException` habría dado un 500. Ahora
     se mapea explícitamente a 400 y se prueba con el servidor arrancado (`RANDOM_PORT`).
   - **Lección (Spring):** MockMvc simula la capa MVC, pero no el contenedor de servlets. Los límites de subida y el
     análisis del multipart solo se prueban con el servidor real.
   - **Preparación para la i18n:** los textos de error se guardan en `messages.properties` y se resuelven con el
     `MessageSource` de Spring.
2. **Ronda 2: aprobada.**

**Resultado:** 33 requisitos, 97 escenarios y 20 tareas.

## 2026-12-02 · Cambio 5: implementación, revisión y QA

**Implementación:** 20 tareas y 680 tests.
- **Spring Boot 4.2:** `spring-boot-starter-web` está obsoleto en favor de `spring-boot-starter-webmvc`, y las
  anotaciones de test (`@WebMvcTest`…) se han movido a `org.springframework.boot.webmvc.test.autoconfigure`.
- **Código compartido:** el código común del extractor se sacó a `ClaudeMessageCaller` para reutilizarlo en el
  clasificador. Los tests del cambio 4 no cambiaron sus aserciones.
- **Arranque real con curl:** solo escucha en `127.0.0.1`. Probados 422, 400, 415 y 503 (sin clave, sin red).

**Revisión de código: APROBADA a la primera**, con dos huecos que decidió el usuario:
1. **404/405/406 salían con el formato por defecto de Spring, en inglés**, aunque el requisito decía «toda
   respuesta de error». Se precisó el requisito para que cubra solo los casos de la tabla. Esos tres códigos se
   añadirán en el cambio de i18n.
2. **El PDF pasaba por disco:** con `fileSizeThreshold=0`, Tomcat escribía la factura en un temporal. Se
   añadió la tarea 9.4, que fija el umbral igual al tamaño máximo, así que el PDF se queda en memoria.

**QA: OK.**
- Tests: 681, y 682 con `-Pocr`.
- Escenarios: los 97 del cambio tienen test (96 pasan y 1 se salta a propósito, la prueba real de extracción).
  En regresión pasan 306 de 307.
- **Primera llamada real al clasificador**, autorizada por el usuario: factura `F-2026/001` clasificada como
  `[INVOICE]`.

  | Modelo | Tokens de entrada | Tokens de salida | Latencia | Coste |
  |---|---|---|---|---|
  | `claude-haiku-5-5` | 1075 | 92 | 3,2 s | **0,00015 USD** |

  La API aceptó el esquema de clasificación.
- **Coste estimado de un documento completo:** 0,00015 $ de clasificación más unos 0,031 $ de extracción.
  Clasificar con Haiku supone menos del 0,5 % del total.
- **Jar real con curl:** 422, 400, 415, 413 y 503 correctos. No quedan temporales del multipart en disco.

## 2026-12-02 · Cambio 6: `add-api-i18n` (spec)

**Objetivo:** que la API responda en castellano o inglés según `Accept-Language`, usando el `MessageSource` de
Spring con `messages.properties` (es, por defecto) y `messages_en.properties`. El frontend queda fuera y tendrá sus
traducciones en su propio cambio.

**Decisiones del usuario:**
1. **Se traduce todo lo que es nuestro:** los Problem Details y también los mensajes de los hallazgos de
   validación y de los avisos del procesado. La API genera esos mensajes a partir del código y sus datos, para que
   un cliente en inglés no reciba un JSON medio en español.
2. **404, 405 y 406** pasan a tener Problem Details propios en los dos idiomas (quedó pendiente en el cambio 5).
3. **El motivo que escribe Claude al clasificar no se traduce:** es evidencia para quien revisa y suele citar el
   propio documento. Se devuelve tal cual y los prompts no cambian.
4. **El detalle técnico del OCR sale de la respuesta y va al log**, donde lo registra `PdfTextExtractor`.
5. **Argumentos canónicos** en los mensajes de los dos idiomas (`180.00`, `2026-11-27`), iguales a los del JSON. El
   formato local queda para el frontend.
6. **Se elimina `Finding.message`:** el texto se genera solo en la API, a partir de una única fuente (los ficheros
   de mensajes).

**Diseño:**
- **Resolución del idioma:** un `ApiLocaleResolver` propio con `Locale.LanguageRange.parse` y `Locale.lookup`. Se
  descarta `AcceptHeaderLocaleResolver` porque, ante una cabecera mal formada, usa el idioma de la JVM.
- **Cabeceras:** todas las respuestas llevan `Content-Language` y `Vary: Accept-Language`.
- **Dominio sin idiomas:** el dominio expone códigos y argumentos, y la API resuelve los textos con `finding.<CODE>`
  y `warning.<CODE>`. Una regla ArchUnit deja `MessageSource` solo en `document.api`.

**Revisión de la spec: aprobada a la primera.** El revisor ejecutó con Java la tabla de resolución de idioma y
recalculó los argumentos a mano. Dejó 9 mejoras, todas aplicadas, entre ellas:
- la lista completa de los tests existentes que se tocan;
- un 413 real en inglés;
- el detalle del OCR en una sola línea de log;
- `always-use-message-format=false` fijado.

**Resultado:** 16 requisitos, 70 escenarios y 14 tareas.

**Implementación:** 742 tests (743 con `-Pocr`), frente a 681 antes del cambio. 70 de 70 escenarios cubiertos.
- **Piezas nuevas:**
  - `ApiLocaleResolver`, declarado como bean `localeResolver` en `ApiWebConfiguration`;
  - `ContentLanguageFilter`, que añade `Content-Language` y `Vary`;
  - `ApiMessages`, que resuelve los textos con `MessageSource`;
  - `messages_en.properties`.
- **Jar real con curl:** 422 en inglés (`Content-Language: en`) y en castellano sin cabecera; 405 con `Allow:
  POST`; 404 y 406 con nuestros Problem Details.
- **Detalle de Spring:** fuera del `DispatcherServlet` (por ejemplo, al llamar al handler directamente en un test
  unitario) nadie rellena `LocaleContextHolder`, así que el test tiene que fijarlo él.
- La tarea 8.2 (esta bitácora) la hace la sesión principal, porque el implementer no escribe en `docs/`.

**Revisión de código: aprobada sin bloqueos.** El revisor probó el `ApiLocaleResolver` con 31 cabeceras raras
(vacías, de 20 000 caracteres, con pesos imposibles…); ninguna lanza una excepción. Se aplicaron sus 3 mejoras:
1. Regla ArchUnit con `areAssignableTo`, que también detecta implementaciones y envoltorios.
2. Documentado el caso `en-US;q=0, en` → `es`: `Locale.lookup` descarta también el idioma base.
3. Si faltara una clave `problem.*`, se usan los textos de `internal-error` en lugar de la página `/error` de Spring.

**QA: LISTO.**
- 744 tests (745 con `-Pocr`).
- 70 de 70 escenarios cubiertos.
- 61 claves idénticas en las dos tablas.
- Prueba real del jar con curl: 422, 404, 405, 406 y 413 (con un fichero de más de 10 MiB) en los dos idiomas. Las
  cabeceras `fr` y `en;q=abc` caen en castellano. Todas las respuestas llevan `Vary` y `application/problem+json`.

**Lección:** `Locale.lookup` no es intuitivo con exclusiones (`q=0`). Merece la pena probar con cabeceras reales
cualquier pieza que dependa de la biblioteca estándar.

## 2026-12-02 · Cambio 7: `add-persistence-docker` (spec)

**Objetivo:** guardar en PostgreSQL los documentos procesados y levantar la demo completa con `docker compose up`.

**Decisiones del usuario:**
- **Sin empresas, NIF ni MCP.** El usuario propuso guardar empresas por NIF para un futuro servidor MCP y luego lo
  descartó: irá en otro proyecto, con una idea que encaje mejor. Antes se aclaró que el NIF no siempre está en el
  documento: el del emisor es obligatorio en las facturas, el del destinatario no siempre, y un albarán puede no
  llevar ninguno.
- **Duplicados:** con el mismo SHA-256 se devuelve el documento guardado, sin volver a llamar al LLM.
- **Rechazos y fallos del LLM:** no se guardan.
- **ORM:** Spring Data JPA + Hibernate, con Flyway para las migraciones y `ddl-auto=validate`.

**Diseño:**
- **Tablas:**
  - `document`: los metadatos en columnas y el resultado en `jsonb`, con un formato propio y versionado.
  - `document_content`: el PDF en `bytea`, separado y sin asociación JPA, para no cargarlo al consultar.
  - `llm_call`: una fila por llamada al LLM.
- **API:**
  - `POST /api/documents`: 201 con `Location` si el documento es nuevo, 200 si es un duplicado.
  - `GET /api/documents/{id}`, con los mensajes en el idioma de la petición.
  - Un id inexistente da 404 `document-not-found`.
- **Arquitectura:** un `DocumentService` sin Spring, con un puerto de repositorio. No hay ninguna transacción
  abierta durante la llamada al LLM.
- **Docker Compose:**
  - imagen del backend multietapa con Tesseract y usuario no root;
  - el backend escucha en `0.0.0.0` dentro del contenedor y se publica en `127.0.0.1:8080`;
  - la clave llega solo en tiempo de ejecución.
- **Prueba de humo** (`scripts/smoke-compose.sh`): usa un proyecto de Compose aparte, un fichero de entorno temporal
  y la clave vacía, que comprueba dentro del contenedor. No puede gastar dinero ni tocar el `.env`.
- **Desarrollo:** `./mvnw spring-boot:test-run` arranca la aplicación con un PostgreSQL de Testcontainers.

**Revisión de la spec:**
- **Ronda 1, bloqueada (4 bloqueos):**
  1. un requisito de i18n seguía hablando de «la respuesta 200»;
  2. un test de configuración se rompía sin tarea que lo previera;
  3. un escenario de Compose no era determinista;
  4. la limpieza del script tras un fallo no se podía probar.
- **Ronda 2, aprobada.** Entre las mejoras aplicadas están estas trampas de JPA:
  - `save` con id asignado hace `merge` (un UPDATE silencioso), así que se usa `Persistable` o `persist`;
  - la excepción de duplicado tiene que ser unchecked para que `@Transactional` haga rollback;
  - un `@OneToOne` no es perezoso sin instrumentar el bytecode;
  - los tipos que `ddl-auto=validate` rechaza.

**Resultado:** 33 requisitos, 88 escenarios y 17 tareas.

**Implementación:** 806 tests (807 con `-Pocr`), frente a 745 antes del cambio. 88 de 88 escenarios con traza.
- **Imágenes:**
  - `postgres:17.12-alpine`, la misma en Compose y en Testcontainers;
  - backend con `maven:3.9.14-eclipse-temurin-21` para construir y `eclipse-temurin:21.0.9_10-jre-noble` para
    ejecutar, con el UID 10001.
- **Testcontainers 2.0.5** encontró solo el socket de Docker Desktop (`~/.docker/desktop/docker.sock`), sin
  configurar nada.
- **Prueba de humo:** dura unos 33 s y comprueba el 422, el 503, que un documento sobrevive al reinicio, la clave
  vacía y que no hay secretos en la imagen. La limpieza queda vacía tanto con éxito como con interrupción. El
  `mtime` del `.env` no cambia.
- **`./mvnw spring-boot:test-run`** arranca contra un PostgreSQL efímero.
- **Ajuste de la spec:** la ejecución interrumpida pasa de `timeout -s INT 60` a `20`. Con la imagen en caché, el
  script terminaba antes de 60 s y no se interrumpía. Con 20 s se corta durante el reinicio y sale con 124.
- **Lección:** los PDF de `TestPdfs` no son deterministas (cambia el `/ID`), así que los tests de duplicados
  reutilizan el mismo array de bytes.
- **Interrupción:** el implementer se paró por el límite de uso de 5 horas, y se reanudó desde el punto exacto.

**Revisión de código: aprobada sin bloqueos.** El revisor comprobó además que el OCR real funciona dentro del
contenedor (Tesseract `spa` a 300 ppp). Se aplicaron 3 mejoras:
1. El trap del script escribe en los descriptores guardados, para que sus mensajes se vean aunque llegue un Ctrl+C
   durante una orden con salida redirigida.
2. El Dockerfile copia `target/*.jar` comprobando que solo hay uno, sin fijar la versión.
3. Se deshizo un cambio cosmético de imports.

**QA: LISTO.**
- 806 tests (807 con `-Pocr`), 88 de 88 escenarios y la prueba de humo en 24 s.
- **Persistencia comprobada a mano en PostgreSQL:**
  - 201 → 200 con el mismo id;
  - `GET` en es/en;
  - una fila en `document` y en `document_content` (595 bytes), 0 en `llm_call`;
  - Flyway con V1;
  - el documento sobrevive a `down`/`up`.
- **Seguridad:** sin secretos en la imagen ni en los logs, y el backend corre con el UID 10001.
- **Observaciones:**
  - Las únicas trazas del log de build vienen de `MismatchedSchemaTest`, que hace fallar el arranque a propósito.
  - El tiempo de interrupción se bajó de 20 a 12 s, porque el script completo ya tardaba solo 24 s.

**Lección:** una prueba que depende de un tiempo fijo frente a la duración de otro proceso se vuelve frágil cuando
ese proceso se acelera (aquí, por la caché de la imagen). Hay que anotar siempre el margen.

## 2026-12-08 · Cambio 8: `add-human-review` (spec)

**Objetivo:** que una persona pueda encontrar los documentos dudosos, ver el PDF, corregir campos, y aprobar o rechazar
el documento. Solo backend; el frontend va en el cambio siguiente.

**Decisiones del usuario:**
1. **Se puede aprobar con errores de validación**, pero con un motivo escrito que queda guardado. Los datos deben
   reflejar el papel, y a veces es el papel el que está mal.
2. **La revisión de los documentos `VALID` es opcional:** no entran en la lista de pendientes, pero se pueden revisar.
3. **Cada acción lleva un nombre escrito a mano.** No hay login, así que nadie comprueba que sea verdad.

**Diseño:**
- **Dos estados separados:** el del procesado no cambia nunca; el de revisión es `NOT_REQUIRED`, `PENDING`, `APPROVED` o
  `REJECTED`, y los dos últimos son finales.
- **El original no se toca:** los datos actuales se calculan aplicando el historial de correcciones sobre lo que extrajo
  el LLM. Así la evaluación podrá comparar modelos con los datos originales.
- **Un campo corregido no lleva cita** y no da `SIN_RESPALDO`. El resto de las reglas se le aplica igual.
- **Concurrencia:** bloqueo optimista con un número de versión; si no es el actual, 409.
- **Arquitectura:** la lógica vive en el módulo `review`, sin Spring. Migración `V2`, sin tocar `V1`.

**Revisión de la spec:**
- **Ronda 1, bloqueada (4 bloqueos):**
  1. no usaba Bean Validation, que pide `CLAUDE.md`;
  2. Jackson leía `"version": 0.9` como `0`, y eso se saltaba el control de versiones;
  3. al borrar una línea corregida, la siguiente heredaba su exención de cita;
  4. vaciar campos y añadir o borrar líneas no se probaba por HTTP.
- **Ronda 2, aprobada.** El revisor montó el diseño del JSON estricto en una aplicación aparte para comprobarlo. Además, la
  prueba de humo pasa al puerto 18080, para poder ejecutarla sin parar la demo.

**Petición del usuario al aprobar:** la lista de documentos muestra los modelos de IA que procesaron cada uno
(`llm.calls`, con etapa, proveedor y modelo). Salen de `llm_call`, así que no hace falta migración y son los que se usaron
de verdad, no los configurados ahora. Como mucho 3 consultas por página, sin N+1.

**Resultado:** 43 requisitos, 115 escenarios (67 nuevos y 48 copiados de requisitos modificados) y 19 tareas.

**Lección:** las conversiones automáticas del JSON no son inofensivas cuando el dato protege algo, como una versión.

**Implementación:** 926 tests (927 con `-Pocr`), frente a 806 antes del cambio. Todos los escenarios con traza.
- **Migración `V2`:** se prueba con un volcado real de `V1`, generado antes de crearla.
- **Copia y restauración:** probadas con un proyecto de Compose aparte, también volviendo a la versión anterior.
- **La prueba de humo** se ejecuta en el puerto 18080, con la demo del usuario en marcha y sin tocarla.

**Revisión de código: aprobada sin bloqueos.** El revisor hizo pruebas propias:
- 400 secuencias aleatorias de correcciones, comparadas con un modelo independiente;
- 20 rondas de 8 correcciones simultáneas: siempre gana una y las otras siete reciben 409;
- cambió el código para que leyera y después escribiera, y comprobó que el test de carrera lo detecta.

**Límite aceptado:** un motivo hecho solo con ciertos caracteres invisibles poco comunes pasa como válido. No ocurre por
accidente, y la aplicación tampoco puede juzgar si un motivo visible tiene sentido.

**QA: LISTO.** 926 tests (927 con `-Pocr`) y 115 de 115 escenarios. Además, 90 comprobaciones sobre la aplicación real, en
un proyecto de Compose aparte y sin LLM:
- la aplicación migra de V1 a V2 una base de datos con documentos;
- corregir el total elimina el error y conserva el valor original. El resultado guardado es idéntico antes y después;
- aprobar con errores o rechazar sin motivo da 422, y cualquier acción sobre un documento cerrado, 409;
- los logs no llevan nombres, motivos ni valores.

## 2026-12-08 · Cambio 9: `add-processing-progress` (spec)

**Objetivo:** que el backend avise en directo al empezar cada paso del procesado, para que la pantalla de carga del frontend
enseñe lo que ocurre de verdad.

**Decisiones del usuario sobre el frontend, que será el cambio 10:**
- flujo completo desde la primera versión: subir, lista, PDF junto a los datos, corregir, aprobar y rechazar;
- aspecto a medio camino entre herramienta y escaparate, con cargas vistosas mientras trabaja el LLM;
- pasos reales y no una animación inventada, aunque obligue a hacer antes este cambio;
- Tailwind + shadcn/ui.

**Diseño:**
- **SSE en la misma ruta:** `POST /api/documents` con `Accept: text/event-stream` envía un evento `step` al empezar cada
  paso y termina con un único `document` o `error`. Sin ese `Accept`, la subida responde igual que antes.
- **Sin hilos nuevos:** los eventos se escriben en el hilo de la petición, que ya esperaba al LLM. Así no hay tiempo límite
  asíncrono, ni cola, ni hay que pasar el idioma a otro hilo.
- **Dominio sin Spring:** el pipeline avisa mediante una interfaz propia, `ProgressListener`. Si quien escucha falla, el
  procesado sigue.
- **Si el cliente se desconecta**, el procesado termina y se guarda: la llamada al LLM ya está pagada.

**Revisión de la spec: aprobada a la primera**, con 7 mejoras aplicadas. Entre ellas, un escenario para un fallo justo
después de guardar, y un test de parada que no cierre el PostgreSQL que comparte toda la suite.

**Resultado:** 21 requisitos, 51 escenarios (30 nuevos y 21 copiados de requisitos modificados) y 9 tareas.

**Forma de trabajo:** el usuario aprueba esta spec y pide hacer todo el frontend de una tirada, sin parar a aprobar los pasos
intermedios; corregirá sobre el resultado. Las revisiones de los agentes se mantienen.

**Implementación:** 966 tests (967 con `-Pocr`), según el informe del `implementer`.
- `ProgressStream` escribe los eventos, y `ProgressListener` es la interfaz con la que avisa el pipeline.
- Los puertos `DocumentClassifier` y `DocumentExtractor` ganan `model()`, para decir qué modelo va a trabajar.
- Los tests del flujo usan el servidor real: el clasificador falso espera a que el test haya leído el evento anterior, así
  que fallarían si los eventos llegaran todos juntos al final.

**Revisión de código: aprobada sin bloqueos.** El revisor comparó la versión anterior y la nueva con servidores reales y la
subida normal responde igual, salvo el texto y la cabecera `Accept` del 406. También introdujo seis fallos a propósito en una
copia, y los tests detectaron los seis.

**QA: LISTO.** 966 tests (967 con `-Pocr`) y 51 de 51 escenarios. En la aplicación real, sin LLM: los avisos del OCR llegan
página a página, un cliente que se desconecta a mitad no impide guardar el documento, y los errores salen en es y en.

## 2026-12-08 · Cambio 10: `add-web-ui` (spec)

**Objetivo:** la interfaz web completa en React, para probar todo el flujo desde el navegador: subir un PDF, ver el procesado
en directo, consultar la lista, y revisar cada documento con el PDF al lado.

Las decisiones del usuario sobre alcance, aspecto, carga y estilos están en la entrada del cambio 9.

**Revisión de la spec, ronda 1: bloqueada** por cuatro casos que permitían guardar un dato equivocado o aprobar sin verlo:
- si se pierde la respuesta al guardar una línea nueva, repetir la guardaba dos veces;
- una fecha a medio escribir podía borrar la que había, porque el navegador la entrega igual que una vacía;
- la recarga automática al volver a la pestaña podía hacer que se aprobara una versión que la persona no había visto;
- `1.234` se rechaza en castellano por ambiguo, pero al cambiar a inglés pasaba a valer 1,234.

**Ronda 2: aprobada**, con tres mejoras pequeñas ya aplicadas. Resultado: 73 requisitos, 138 escenarios y 26 tareas en 6
bloques. El usuario pidió hacer el front de una tirada, así que no aprueba esta spec antes de implementarla.

**Diseño:**
- **Un solo origen:** nginx sirve la web en `127.0.0.1:3000` y reenvía `/api` al backend, así que no hace falta CORS. Rechaza
  las peticiones que llegan desde otras webs.
- **El código de producción del backend no cambia.** Un test suyo genera respuestas JSON reales, que el front valida con sus
  esquemas: si los dos se separan, falla un test.
- **Tests con navegador** contra las imágenes reales y un servidor falso de Anthropic, en una red sin salida a Internet.
- **Aspecto «la mesa de revisión»:** papel, tinta, tique y rotulador. El amarillo solo marca evidencia del documento.
- **Pantalla de carga:** las páginas reales del PDF y un tique que imprime una línea con cada evento recibido.

**Implementación, bloques 1 y 2** (base, lista, despliegue y entorno con navegador), según el informe del `implementer`: 992
tests en el backend, 137 en el front y 6 con navegador.
- **Un fallo que solo apareció con el navegador real:** zod compila sus esquemas con `new Function`, y la política de
  seguridad de la página lo bloquea. Se resuelve con `jitless: true`.

**Implementación, bloques 3 y 4** (detalle con visor, y subida con procesado en directo), según el informe del
`implementer`: 366 tests en el front y 20 con navegador.
- **Esperas largas:** la pantalla de carga se probó con un LLM falso a 13 s por llamada. La línea en curso imprime un punto por
  segundo, para que no parezca colgada.
- **Un hueco que costaba dinero:** si el servidor fallaba al instante, la segunda pulsación de un doble clic en «Reintentar»
  enviaba otra petición. Está corregido y tiene su test.

**Implementación, bloques 5 y 6** (corregir, aprobar, rechazar, conflictos, accesibilidad y documentación), según el informe
del `implementer`: 569 tests en el front, 29 con navegador y 138 de 138 escenarios citados.
- **Secuencias aleatorias contra un modelo independiente:** 600, de 40 pasos. Encontraron un fallo real, ya corregido: con dos
  peticiones perdidas iguales se duplicaba una línea nueva.
- **Un fallo que solo se veía en la imagen de producción:** en el tema oscuro, el sello era casi ilegible, porque el
  compilador de CSS reescribe `light-dark()`.
- **Una corrección en la spec:** el escenario «Conversión de cada tipo» pedía enviar un NIF igual al que ya había, y eso no es
  un cambio.

**Revisión de código, ronda 1: cambios necesarios.** Al corregir un texto de dos renglones, como una dirección, el campo de
texto del navegador quitaba el salto sin poner un espacio, y se guardaba «C/ Mayor 128001 Madrid» sin avisar. La spec no
contemplaba valores de varios renglones. Se añadió la regla (los saltos y caracteres de control pasan a un espacio, y los
invisibles se quitan) con la tarea 5.6, y los tests que faltaban.

**Ronda 2: aprobada.** El revisor probó la conversión con 2 millones de textos aleatorios, y repitió las mutaciones: los tests
nuevos detectan todas las que cambian el comportamiento.

**QA: LISTO.** 992 tests en el backend (993 con `-Pocr`), 598 en el front, 31 con navegador y 141 de 141 escenarios.
- **Recorrido completo con un navegador real** y un LLM falso, sin salida a Internet: subir, duplicado, corregir un importe y
  una dirección de dos renglones, aprobar, rechazar, filtros, inglés y tema oscuro.
- **Ensayo de la actualización de una demo con datos,** en un proyecto aparte: los documentos creados con `main` siguen ahí
  y se ven en la web.
- **Quedan cuatro detalles visuales menores,** para corregir con lo que diga el usuario al probarla.

**Pruebas del usuario y paleta cálida.** Para probar la web se generaron siete PDF sintéticos:
- dos facturas correctas, una de ellas con IRPF;
- una factura con tres errores a propósito;
- dos albaranes, uno de ellos de dos páginas;
- una factura escaneada;
- una carta no soportada.

Tras probarla, el usuario pidió colores más cálidos, tirando al rojo, y se aplicó una paleta nueva (tarea 5.7):
- **Fondos y texto:** fondo crema y texto marrón.
- **Acción:** terracota.
- **Errores:** carmesí rosado, para no confundirlos con la acción. Además, «Rechazar» pasa a llevar solo contorno.
- **Contrastes:** un test unitario los calcula leyendo el propio CSS.

**Una decisión de proceso:** en retoques pequeños y reversibles como este no hace falta el ciclo completo de revisores. Basta
con comprobar que compila y pasan los tests, y el usuario prueba y decide.

**`CLAUDE.md` sin tocar:** las normas del frontend quedan redactadas en la tarea 6.3, pendientes del visto bueno del usuario.

## 2026-12-10 · Cambio 11: `add-model-evaluation` (implementación)

**Objetivo:** comparar Haiku, Sonnet y Opus 5.5 como extractores con el pipeline real y un dataset etiquetado, sin gastar
nada en el desarrollo: todas las llamadas reales (tareas 9.x) se hacen después, con el visto bueno del usuario.

**Qué se ha hecho (bloques 1 a 8):**
- **Fábrica de extractores por modelo** (`DocumentExtractorFactory`): un extractor por modelo con los mismos ajustes, su
  huella (`promptsSha256` de los prompts y los esquemas) y los precios. La lógica no conoce el SDK.
- **Dataset v1 generado en Java** (`evaluation/dataset/v1/`, unos 800 KB): 26 PDF con tres maquetaciones, datos inventados
  con CIF de control válido, errores sembrados y 4 escaneados. Es determinista: dos generaciones dan los mismos bytes. Al
  principio no lo era, porque las fuentes compartidas entre documentos arrastraban números de objeto; ahora cada PDF
  tiene las suyas.
- **Verdad de referencia comprobada:** las 23 etiquetas pasan por los validadores reales y dan justo la decisión y los
  hallazgos esperados, sin ninguna cita sin respaldo.
- **Ejecutor sin Spring** (`EvaluationRunner`): plan gratis, comprobaciones antes de gastar (clave, reintentos, precios,
  OCR, huella, piloto terminada), tope global con el peor caso, registro de cada intento vaciado al disco, reanudación,
  coste imputado a los cortes sin metadatos y el informe en Markdown y JSON.
- **Lanzador aislado** (`EvaluationApplication`, perfil de Maven `eval`): sin autoconfiguración, sin base de datos ni
  servidor web, sin reintentos y con 600 s de tiempo máximo. La demo no lo carga y su jar no cambia de clase principal.

**Un efecto lateral:** al fijar `start-class` en el `pom.xml`, `./mvnw spring-boot:test-run` ya no encuentra solo la clase de
los tests; el README indica ahora `-Dstart-class=com.docintel.TestBackendApplication`.

## 2026-12-10 · Cambio 11: `add-model-evaluation` (resultados)

**Qué se ha ejecutado:** la piloto (2 documentos) y la pasada completa (los 26 del dataset v1) con Haiku, Sonnet y Opus 5.5,
con id `2026-12-10`. Los 78 pares terminaron en `COMPLETED`. Resultados en `docs/evaluacion/2026-12-10/`.

| | Haiku 5.5 | Sonnet 5.5 | Opus 5.5 |
|---|---|---|---|
| Campos de cabecera | 99,5 % | 99,5 % | 99,5 % |
| Líneas de detalle | 95,3 % | 73,3 % | 98,0 % |
| Inventados / citas sin respaldo | 0 / 0 % | 0 / 0 % | 0 / 0 % |
| Errores sembrados detectados | 6/6 | 6/6 | 6/6 |
| Acuerdo con la decisión esperada | 92,3 % | 84,6 % | 92,3 % |
| Latencia media | 8,7 s | 10,1 s | 15,8 s |
| Coste por documento | 0,0017 USD | 0,022 USD | 0,050 USD |

La clasificación (100 % en los tres) la hace siempre Haiku, así que no distingue a los extractores.

**Qué modelo conviene: Haiku 5.5.** Saca prácticamente la misma calidad que Opus, cuesta unas 30 veces menos y es el más
rápido. Opus solo gana en 4 líneas de detalle de 150, que no compensan su precio para este caso.

**Qué falla cada modelo:**
- **Los tres, el signo de la retención.** En `inv-04` e `inv-05` el PDF imprime la retención en negativo («-71,96 €») y los
  modelos la copian así; la etiqueta la espera en positivo. Como los tres fallan igual, el fallo es del prompt, que no dice
  qué signo usar, y por eso esas dos facturas acaban en revisión sin motivo. Se corrige con un prompt v2 en un cambio aparte.
- **Sonnet, en la factura larga.** En `inv-07` (3 páginas y 40 líneas) devolvió solo 3 líneas sin avisar. El validador lo
  cazó (la suma de las líneas no cuadraba con la base) y la mandó a revisión: es justo el papel de la validación en Java.
- **Sonnet, con el OCR.** En `inv-10` (escaneada) el OCR leyó «5 l» como «5 |» y Sonnet dejó vacías las cantidades;
  Haiku y Opus las sacaron bien.

**Gasto real frente al estimado:** 1,92 USD en total (0,13 la piloto y 1,78 la pasada completa), con un tope de 4 USD. La
piloto salió un 25 % por encima de lo estimado porque los modelos escriben algo más de lo previsto; con esa corrección, la
proyección de la pasada completa (≈ 1,8 USD) acertó.

**Limitaciones:** el dataset es sintético, con PDF limpios y tres maquetaciones; los documentos reales serán peores. Con 26
documentos, diferencias de uno o dos puntos no son concluyentes: lo que sí es claro es el fallo de Sonnet en la factura larga
y el problema del signo de la retención, común a los tres.

## Pendiente de documentar

- [x] Explicación de la interfaz `DocumentExtractor` y del patrón de adaptadores.
- [ ] Resultado de la revisión de código y QA del cambio 1.
- [ ] Diagrama de arquitectura (módulos y flujo de procesamiento).
