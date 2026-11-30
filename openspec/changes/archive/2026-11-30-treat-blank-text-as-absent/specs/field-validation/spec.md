## MODIFIED Requirements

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
- **ENTONCES** (THEN) hay exactamente un hallazgo en `issuer.taxId`: `FORMATO_INVALIDO` `ERROR` con `"ES"` en el mensaje
- **Y** no hay hallazgo `CAMPO_OBLIGATORIO_AUSENTE` en `issuer.taxId`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: Opcionales en blanco en la salida bruta
- **DADO** (GIVEN) la salida bruta de la factura `F-2026/001` con su texto de página, salvo que `series` es `{ value: "   ", page: 1, quote: "Serie:" }` y `paymentMethod` es `{ value: "", page: 1, quote: "Forma de pago:" }`
- **CUANDO** (WHEN) se normaliza y se valida
- **ENTONCES** (THEN) `series` y `paymentMethod` son campos ausentes
- **Y** no hay ningún hallazgo y la decisión es `VALID`
