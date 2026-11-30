# Informe QA: treat-blank-text-as-absent

- **Fecha:** 2026-11-30
- **Rama:** `change/treat-blank-text-as-absent` (código del cambio sin commitear en `backend/`)
- **Agente:** qa-evaluator (paso 6)
- **Resultado:** OK

## 1. Build y tests

Java 21 (`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`), desde `backend/`:

| Comando | Resultado |
|---|---|
| `./mvnw -B clean verify` | `BUILD SUCCESS`, exit 0. `Tests run: 280, Failures: 0, Errors: 0, Skipped: 0` |
| `env -u ANTHROPIC_API_KEY ./mvnw -o -B verify` | `BUILD SUCCESS`, exit 0. `Tests run: 280, Failures: 0, Errors: 0, Skipped: 0` (280 esperados) |

Únicos avisos en la salida: los de carga dinámica del agente de Byte Buddy (Mockito), no relacionados con el cambio
(`WARNING: A Java agent has been loaded dynamically (.../byte-buddy-agent-1.18.17.jar)`).

25 ficheros `TEST-*.xml` en `backend/target/surefire-reports/`, incluido el nuevo `SpacesTest`.
No hay Docker Compose ni frontend en el repositorio todavía, así que no se comprueba el arranque.

Sin evaluación de LLM: el cambio solo toca la normalización determinista. No se ha hecho ninguna llamada a un LLM.

## 2. Validación OpenSpec

| Comando | Resultado |
|---|---|
| `bash -ilc 'openspec validate treat-blank-text-as-absent --strict'` | `Change 'treat-blank-text-as-absent' is valid` |
| `bash -ilc 'openspec validate --specs --strict'` | `✓ spec/document-classification`, `✓ spec/extraction-schema`, `✓ spec/field-validation`, `Totals: 3 passed, 0 failed (3 items)` |

(Se ignoran los avisos de `bash -i` sobre el control de trabajos.)

## 3. Tareas

`tasks.md`: 8 casillas `[x]`, 0 casillas `[ ]` (1.1 a 1.5, 2.1, 3.1, 3.2).

## 4. Matriz de trazabilidad del cambio

Método: cada `#### Scenario` de los deltas se cruza con los comentarios
`// Spec: <capability> / Requirement: <req> / Scenario: <esc>` de `backend/src/test` y el estado de los
métodos que los siguen en `backend/target/surefire-reports` (en los tests parametrizados cuentan todas las
invocaciones).

**Cambio:** 29 escenarios, 29 OK, 0 con problemas
| Capacidad | Requisito | Escenario | Test | Estado |
|---|---|---|---|---|
| extraction-schema | Texto en blanco equivale a campo ausente | Número de factura vacío con evidencia | InvoiceNormalizerTest#numeroDeFacturaVacioConEvidencia | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Número de factura con solo espacios | InvoiceNormalizerTest#numeroDeFacturaConSoloEspacios | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Espacio y tabulador en un campo opcional | InvoiceNormalizerTest#espacioYTabuladorEnUnCampoOpcional | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Solo espacios duros | InvoiceNormalizerTest#soloEspaciosDuros | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Campos de fecha, importe, porcentaje y moneda en blanco | InvoiceNormalizerTest#camposDeFechaImportePorcentajeYMonedaEnBlanco | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Campos del albarán en blanco | DeliveryNoteNormalizerTest#camposDelAlbaranEnBlanco | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Firma de recepción como cadena en blanco | DeliveryNoteNormalizerTest#firmaDeRecepcionComoCadenaEnBlanco | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Valor en blanco con página no válida | InvoiceNormalizerTest#valorEnBlancoConPaginaCero, InvoiceNormalizerTest#valorEnBlancoConPaginaNoEnteraYCitaNoTextual | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Texto con contenido se conserva sin recortar | InvoiceNormalizerTest#textoConContenidoSeConservaSinRecortar | PASS |
| extraction-schema | Texto en blanco equivale a campo ausente | Importe con contenido no numérico sigue siendo incidencia | InvoiceNormalizerTest#importeConContenidoNoNumericoSigueSiendoIncidencia | PASS |
| extraction-schema | Normalización de identificadores fiscales | NIF con guion y minúsculas | PercentageCurrencyTaxIdParserTest#nifConGuionYMinusculas | PASS |
| extraction-schema | Normalización de identificadores fiscales | NIF-IVA con prefijo ES | PercentageCurrencyTaxIdParserTest#nifIvaConPrefijoEs | PASS |
| extraction-schema | Normalización de identificadores fiscales | Prefijo ES con espacio y minúsculas | PercentageCurrencyTaxIdParserTest#prefijoEsConEspacioYMinusculas | PASS |
| extraction-schema | Normalización de identificadores fiscales | Identificador extranjero se conserva | InvoiceNormalizerTest#identificadorExtranjeroSeConservaSinIncidencia, PercentageCurrencyTaxIdParserTest#identificadorExtranjeroSeConserva | PASS |
| extraction-schema | Normalización de identificadores fiscales | NIF con control incorrecto se conserva | InvoiceNormalizerTest#nifConControlIncorrectoSeConservaSinIncidencia, PercentageCurrencyTaxIdParserTest#nifConControlIncorrectoSeConserva | PASS |
| extraction-schema | Normalización de identificadores fiscales | NIF en blanco desde el origen | InvoiceNormalizerTest#nifEnBlancoDesdeElOrigen | PASS |
| extraction-schema | Normalización de identificadores fiscales | NIF reducido al prefijo de país | InvoiceNormalizerTest#nifReducidoAlPrefijoDePais | PASS |
| extraction-schema | Normalización de identificadores fiscales | NIF formado solo por separadores | DeliveryNoteNormalizerTest#nifFormadoSoloPorSeparadores | PASS |
| extraction-schema | Incidencias de formato | Incidencia en una línea | InvoiceNormalizerTest#incidenciaEnUnaLinea | PASS |
| extraction-schema | Incidencias de formato | Página bruta no válida | InvoiceNormalizerTest#paginaBrutaNoValida | PASS |
| extraction-schema | Incidencias de formato | Valor bruto nulo con evidencia | InvoiceNormalizerTest#valorBrutoNuloConEvidencia | PASS |
| extraction-schema | Incidencias de formato | Campo bruto que no es un objeto | InvoiceNormalizerTest#campoBrutoQueNoEsUnObjeto | PASS |
| field-validation | Campos obligatorios de la factura | Falta el NIF del emisor | InvoiceValidatorTest#faltaElNifDelEmisor | PASS |
| field-validation | Campos obligatorios de la factura | Falta el total | InvoiceValidatorTest#faltaElTotal | PASS |
| field-validation | Campos obligatorios de la factura | Opcionales ausentes no generan hallazgos | InvoiceValidatorTest#opcionalesAusentesNoGeneranHallazgos | PASS |
| field-validation | Campos obligatorios de la factura | Número de factura en blanco en la salida bruta | InvoiceValidatorTest#numeroDeFacturaEnBlancoEnLaSalidaBruta | PASS |
| field-validation | Campos obligatorios de la factura | NIF del emisor en blanco en la salida bruta | InvoiceValidatorTest#nifDelEmisorEnBlancoEnLaSalidaBruta | PASS |
| field-validation | Campos obligatorios de la factura | NIF del emisor reducido al prefijo de país | InvoiceValidatorTest#nifDelEmisorReducidoAlPrefijoDePais | PASS |
| field-validation | Campos obligatorios de la factura | Opcionales en blanco en la salida bruta | InvoiceValidatorTest#opcionalesEnBlancoEnLaSalidaBruta | PASS |

Además, `SpacesTest` (tests unitarios de `Spaces.isBlank`, tarea 1.1) cita el requisito
«Texto en blanco equivale a campo ausente» a nivel de clase, y pasa.

## 5. Regresión: escenarios vigentes de `openspec/specs/`

| Capacidad | Escenarios | Con test y en verde |
|---|---|---|
| document-classification | 14 | 14 |
| extraction-schema | 81 | 81 |
| field-validation | 58 | 58 |
| **Total** | **153** | **153** |

Ningún escenario vigente sin test ni en rojo. No hay comentarios `// Spec:` huérfanos (todos citan un requisito o
escenario que existe en `openspec/specs/` o en los deltas del cambio).

## 6. Hallazgos

Ninguno.
