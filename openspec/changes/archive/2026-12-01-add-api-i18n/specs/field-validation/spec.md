## MODIFIED Requirements

### Requirement: Hallazgos de validación
Cada regla incumplida DEBE (MUST) producir un hallazgo con un código, una severidad (`ERROR` o `WARNING`), la ruta
del campo afectado (por ejemplo `issuer.taxId`, `lines[0].amount`, `taxBreakdown[1].amount`) y la lista ordenada de
argumentos de su código. El hallazgo NO DEBE llevar texto en ningún idioma. La validación DEBE evaluar todas las
reglas y devolver todos los hallazgos, sin detenerse en el primero.

#### Scenario: Varios errores a la vez
- **DADO** (GIVEN) una factura con `number` ausente y `issuer.taxId` `"B12345678"`, y el resto de campos coherentes y respaldados
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente 2 hallazgos: `CAMPO_OBLIGATORIO_AUSENTE` en `number` con argumentos `[]` y `NIF_INVALIDO` en `issuer.taxId` con argumentos `["B12345678"]`, ambos con severidad `ERROR`

#### Scenario: El hallazgo no tiene mensaje
- **DADO** (GIVEN) el record `Finding`
- **CUANDO** (WHEN) se consultan sus componentes
- **ENTONCES** (THEN) son exactamente `code`, `severity`, `path` y `args`, en ese orden

### Requirement: Campos obligatorios de la factura
Una factura DEBE (MUST) tener valor en `number`, `issueDate`, `issuer.name`, `issuer.taxId`, `taxableBase` y
`total`. Cada uno que falte DEBE producir un hallazgo `CAMPO_OBLIGATORIO_AUSENTE` de severidad `ERROR` en su ruta.

#### Scenario: Falta el NIF del emisor
- **DADO** (GIVEN) una factura válida salvo que `issuer.taxId` está ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `CAMPO_OBLIGATORIO_AUSENTE` `ERROR` en `issuer.taxId`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: Falta el total
- **DADO** (GIVEN) una factura válida salvo que `total` está ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo en `total`: `CAMPO_OBLIGATORIO_AUSENTE` `ERROR`
- **Y** no hay hallazgos `REGLA_NO_EVALUABLE` ni `TOTAL_INCOHERENTE`

#### Scenario: Opcionales ausentes no generan hallazgos
- **DADO** (GIVEN) una factura válida sin `series`, `dueDate`, `recipient.address`, `currency` ni `paymentMethod`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay ningún hallazgo sobre esos campos

#### Scenario: Número de factura en blanco en la salida bruta
- **DADO** (GIVEN) la salida bruta de la factura `F-2026/001` con su texto de página, que normalizada y validada da `VALID`, salvo que `number` es `{ value: "", page: 1, quote: "FACTURA Nº" }`
- **CUANDO** (WHEN) se normaliza y se valida, y se repite con `number` `{ value: "   ", page: 1, quote: "FACTURA Nº" }`
- **ENTONCES** (THEN) en ambos casos hay exactamente un hallazgo: `CAMPO_OBLIGATORIO_AUSENTE` `ERROR` en `number`
- **Y** no hay hallazgos `FORMATO_INVALIDO` ni `SIN_RESPALDO`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: NIF del emisor en blanco en la salida bruta
- **DADO** (GIVEN) la salida bruta de la factura `F-2026/001` con su texto de página, salvo que `issuer.taxId` es `{ value: " \t", page: 1, quote: "NIF" }` (un espacio seguido de un tabulador)
- **CUANDO** (WHEN) se normaliza y se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo: `CAMPO_OBLIGATORIO_AUSENTE` `ERROR` en `issuer.taxId`
- **Y** no hay hallazgos `NIF_INVALIDO` ni `FORMATO_INVALIDO`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: NIF del emisor reducido al prefijo de país
- **DADO** (GIVEN) la salida bruta de la factura `F-2026/001` con su texto de página, salvo que `issuer.taxId` es `{ value: "ES", page: 1, quote: "NIF" }`
- **CUANDO** (WHEN) se normaliza y se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo en `issuer.taxId`: `FORMATO_INVALIDO` `ERROR` con argumentos `["ES"]`
- **Y** no hay hallazgo `CAMPO_OBLIGATORIO_AUSENTE` en `issuer.taxId`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: Opcionales en blanco en la salida bruta
- **DADO** (GIVEN) la salida bruta de la factura `F-2026/001` con su texto de página, salvo que `series` es `{ value: "   ", page: 1, quote: "Serie:" }` y `paymentMethod` es `{ value: "", page: 1, quote: "Forma de pago:" }`
- **CUANDO** (WHEN) se normaliza y se valida
- **ENTONCES** (THEN) `series` y `paymentMethod` son campos ausentes
- **Y** no hay ningún hallazgo y la decisión es `VALID`

### Requirement: Incidencias de formato como hallazgos
Cada incidencia de formato del resultado normalizado DEBE (MUST) producir un hallazgo `FORMATO_INVALIDO` (`ERROR`)
en la ruta del campo, con el texto original como único argumento. Un campo obligatorio ausente por una incidencia de
formato NO DEBE producir además `CAMPO_OBLIGATORIO_AUSENTE`.

#### Scenario: Fecha de emisión inexistente
- **DADO** (GIVEN) una factura válida salvo que `issueDate` quedó ausente con una incidencia de formato por el texto `"31/02/2026"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo en `issueDate`: `FORMATO_INVALIDO` `ERROR` con argumentos `["31/02/2026"]`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: Texto original con caracteres especiales
- **DADO** (GIVEN) una factura válida salvo que `total` quedó ausente con una incidencia de formato por el texto `"12'5 {0}"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo en `total`: `FORMATO_INVALIDO` `ERROR` con argumentos `["12'5 {0}"]`, sin cambiar ningún carácter

## ADDED Requirements

### Requirement: Argumentos de los hallazgos
Cada `FindingCode` DEBE (MUST) declarar su número de argumentos y `Finding` DEBE rechazar una lista nula, con
elementos nulos o de otro tamaño, y guardar una copia inmutable. Los argumentos DEBEN ser cadenas canónicas: decimales
con `toPlainString()` y la escala que tengan, fechas ISO 8601 y texto del documento tal cual.

#### Scenario: Número de argumentos por código
- **DADO** (GIVEN) el enumerado `FindingCode`
- **CUANDO** (WHEN) se consulta `argumentCount()` de cada valor
- **ENTONCES** (THEN) es 0 para `CAMPO_OBLIGATORIO_AUSENTE`, `SIN_RESPALDO`, `SIN_LINEAS` y `REGLA_NO_EVALUABLE`; 1 para `FORMATO_INVALIDO`, `NIF_INVALIDO` y `CANTIDAD_NO_POSITIVA`; y 2 para `SUMA_LINEAS_INCOHERENTE`, `TOTAL_INCOHERENTE`, `CUOTA_IVA_INCOHERENTE` y `VENCIMIENTO_ANTERIOR_A_EMISION`

#### Scenario: Argumentos de cada regla
- **DADO** (GIVEN) por separado las facturas y albaranes de los escenarios «Falta el total», «Cita que no está en la página», «CIF con dígito de control incorrecto», «Suma incoherente», «Albarán valorado incoherente», «Total incoherente», «Cuota incorrecta en la segunda entrada», «Vencimiento anterior», «Albarán sin líneas», «Cantidad negativa» y «Solo avisos sigue siendo válido»
- **CUANDO** (WHEN) se validan
- **ENTONCES** (THEN) los argumentos del hallazgo que describe cada escenario son, respectivamente: `[]` (`CAMPO_OBLIGATORIO_AUSENTE`), `[]` (`SIN_RESPALDO`), `["B12345678"]` (`NIF_INVALIDO`), `["150.00", "155.00"]` (`SUMA_LINEAS_INCOHERENTE` en `taxableBase`), `["75.00", "80.00"]` (`SUMA_LINEAS_INCOHERENTE` en `total`), `["180.00", "181.50"]` (`TOTAL_INCOHERENTE`), `["6.00", "5.0000"]` (`CUOTA_IVA_INCOHERENTE`), `["2026-11-26", "2026-11-27"]` (`VENCIMIENTO_ANTERIOR_A_EMISION`), `[]` (`SIN_LINEAS`), `["-2"]` (`CANTIDAD_NO_POSITIVA`) y `[]` (`REGLA_NO_EVALUABLE`)

#### Scenario: Lista de argumentos no válida
- **DADO** (GIVEN) el código `TOTAL_INCOHERENTE`, que lleva 2 argumentos
- **CUANDO** (WHEN) se intenta construir un `Finding` en `total`, por separado, con argumentos `null`, `["180.00"]`, `["180.00", "181.50", "0"]` y `["180.00", null]`
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en todos los casos

#### Scenario: Copia inmutable de los argumentos
- **DADO** (GIVEN) una lista mutable `["180.00", "181.50"]`
- **CUANDO** (WHEN) se construye con ella un `Finding` `TOTAL_INCOHERENTE` en `total`, después se cambia el primer elemento de la lista original a `"0"` y se intenta añadir un elemento a `args()`
- **ENTONCES** (THEN) `args()` sigue siendo `["180.00", "181.50"]` y añadir falla con `UnsupportedOperationException`
