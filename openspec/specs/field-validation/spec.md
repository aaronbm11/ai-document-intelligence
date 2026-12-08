# field-validation Specification

## Purpose

Define las reglas deterministas que comprueban un resultado de extracción normalizado de factura o albarán, los
hallazgos que producen y la decisión global `VALID` / `NEEDS_REVIEW`, de modo que ningún dato dudoso se acepte en
silencio.

## Requirements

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

### Requirement: Decisión global
El resultado de la validación DEBE (MUST) ser `NEEDS_REVIEW` si hay al menos un hallazgo de severidad `ERROR` y
`VALID` en caso contrario. Los hallazgos `WARNING` NO DEBEN cambiar la decisión, pero DEBEN devolverse siempre
junto a ella.

#### Scenario: Factura coherente es válida
- **DADO** (GIVEN) una factura con `number` `"F-2026/001"`, `issueDate` `2026-11-27`, `issuer` `("Suministros Levante SL", "B12345674")`, líneas de importe `100.00` y `50.00`, `taxableBase` `150.00`, `taxBreakdown` `[(150.00, 21, 31.50)]`, sin retención, `total` `181.50` y todas las citas presentes en su página
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) la decisión es `VALID` y no hay hallazgos

#### Scenario: Solo avisos sigue siendo válido
- **DADO** (GIVEN) una factura válida salvo que `lines[1].amount` está ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un único hallazgo `REGLA_NO_EVALUABLE` con severidad `WARNING` en `lines[1].amount`
- **Y** la decisión es `VALID`

#### Scenario: Un error obliga a revisión
- **DADO** (GIVEN) una factura válida salvo que `total` es `180.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) la decisión es `NEEDS_REVIEW`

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

### Requirement: Suma de líneas igual a la base imponible
Si la factura tiene al menos una línea, la suma de `lines[*].amount` DEBE (MUST) ser igual a `taxableBase` con una
tolerancia de ±0,01 inclusive. Si no lo es, se produce `SUMA_LINEAS_INCOHERENTE` (`ERROR`) en `taxableBase`. Una
factura sin líneas no evalúa esta regla.

#### Scenario: Suma coherente
- **DADO** (GIVEN) una factura con líneas de importe `100.00` y `50.00` y `taxableBase` `150.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `SUMA_LINEAS_INCOHERENTE`

#### Scenario: Diferencia en el límite de la tolerancia
- **DADO** (GIVEN) una factura con líneas de importe `100.00` y `50.00` y `taxableBase` `150.01`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `SUMA_LINEAS_INCOHERENTE`

#### Scenario: Suma incoherente
- **DADO** (GIVEN) una factura con líneas de importe `100.00` y `50.00` y `taxableBase` `155.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SUMA_LINEAS_INCOHERENTE` `ERROR` en `taxableBase`

#### Scenario: Factura sin líneas
- **DADO** (GIVEN) una factura con `lines: []`, `taxableBase` `150.00` y `total` coherente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `SUMA_LINEAS_INCOHERENTE` ni `REGLA_NO_EVALUABLE` sobre las líneas

### Requirement: Total coherente con base, IVA e IRPF
`taxableBase` más la suma de `taxBreakdown[*].amount` menos `withholding.amount` DEBE (MUST) ser igual a `total`
con tolerancia ±0,01 inclusive; si no, se produce `TOTAL_INCOHERENTE` (`ERROR`) en `total`. Un desglose vacío suma
0 y una retención sin ningún campo con valor resta 0; si tiene `base` o `rate` pero no `amount`, falta una entrada.

#### Scenario: IVA 21 % sin retención
- **DADO** (GIVEN) una factura con `taxableBase` `150.00`, `taxBreakdown` `[(150.00, 21, 31.50)]`, sin retención y `total` `181.50`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `TOTAL_INCOHERENTE`

#### Scenario: Total incoherente
- **DADO** (GIVEN) una factura con `taxableBase` `150.00`, `taxBreakdown` `[(150.00, 21, 31.50)]`, sin retención y `total` `180.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `TOTAL_INCOHERENTE` `ERROR` en `total`

#### Scenario: Diferencia de dos céntimos
- **DADO** (GIVEN) una factura con `taxableBase` `150.00`, `taxBreakdown` `[(150.00, 21, 31.50)]`, sin retención y `total` `181.52`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `TOTAL_INCOHERENTE` `ERROR` en `total`

#### Scenario: Con retención de IRPF
- **DADO** (GIVEN) una factura con `taxableBase` `150.00`, `taxBreakdown` `[(150.00, 21, 31.50)]`, `withholding` `(150.00, 15, 22.50)` y `total` `159.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `TOTAL_INCOHERENTE`

#### Scenario: Varios tipos de IVA
- **DADO** (GIVEN) una factura con líneas `100.00` y `50.00`, `taxableBase` `150.00`, `taxBreakdown` `[(100.00, 21, 21.00), (50.00, 10, 5.00)]` y `total` `176.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgos `TOTAL_INCOHERENTE` ni `CUOTA_IVA_INCOHERENTE`

#### Scenario: Base imponible ausente
- **DADO** (GIVEN) una factura válida con líneas `100.00` y `50.00`, `taxBreakdown` `[(150.00, 21, 31.50)]` y `total` `181.50`, salvo que `taxableBase` está ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo: `CAMPO_OBLIGATORIO_AUSENTE` `ERROR` en `taxableBase`
- **Y** no hay hallazgos `REGLA_NO_EVALUABLE`, `SUMA_LINEAS_INCOHERENTE` ni `TOTAL_INCOHERENTE`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: Retención parcial sin cuota
- **DADO** (GIVEN) una factura válida con `taxableBase` `150.00`, `taxBreakdown` `[(150.00, 21, 31.50)]`, `total` `159.00` y `withholding` con `base` `150.00`, `rate` `15` y `amount` ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `REGLA_NO_EVALUABLE` `WARNING` en `withholding.amount`
- **Y** no hay hallazgo `TOTAL_INCOHERENTE`

### Requirement: Cuota de IVA coherente con base y tipo
En cada entrada de `taxBreakdown`, `amount` DEBE (MUST) ser igual a `base × rate / 100` con tolerancia ±0,01
inclusive, sin redondear antes de comparar. Si no, se produce `CUOTA_IVA_INCOHERENTE` (`ERROR`) en
`taxBreakdown[i].amount`.

#### Scenario: Cuota correcta
- **DADO** (GIVEN) una entrada de IVA `(150.00, 21, 31.50)`
- **CUANDO** (WHEN) se valida la factura
- **ENTONCES** (THEN) no hay hallazgo `CUOTA_IVA_INCOHERENTE`

#### Scenario: Cuota incorrecta en la segunda entrada
- **DADO** (GIVEN) un desglose `[(100.00, 21, 21.00), (50.00, 10, 6.00)]`
- **CUANDO** (WHEN) se valida la factura
- **ENTONCES** (THEN) hay un hallazgo `CUOTA_IVA_INCOHERENTE` `ERROR` en `taxBreakdown[1].amount`

#### Scenario: Tipo ausente en una entrada
- **DADO** (GIVEN) un desglose `[(150.00, ausente, 31.50)]`
- **CUANDO** (WHEN) se valida la factura
- **ENTONCES** (THEN) hay un hallazgo `REGLA_NO_EVALUABLE` `WARNING` en `taxBreakdown[0].rate`

### Requirement: Regla de coherencia no evaluable
Si a una regla de coherencia aplicable le falta un dato de entrada, la regla NO DEBE (MUST NOT) dar un error de
incoherencia y DEBE producir un único `REGLA_NO_EVALUABLE` (`WARNING`) en la primera entrada ausente según el
orden fijado abajo, saltando las que ya tienen `CAMPO_OBLIGATORIO_AUSENTE` o `FORMATO_INVALIDO`; si no queda
ninguna, no hay aviso. Los avisos de varias reglas con el mismo código y la misma ruta DEBEN emitirse una sola vez.

#### Scenario: Orden de entradas de cada regla
- **DADO** (GIVEN) las reglas de coherencia
- **CUANDO** (WHEN) se buscan sus entradas ausentes
- **ENTONCES** (THEN) el orden es: suma de líneas de factura → `lines[0..n].amount`, `taxableBase`; total → `taxableBase`, `taxBreakdown[0..n].amount`, `withholding.amount`, `total`; cuota de IVA → `taxBreakdown[i].base`, `taxBreakdown[i].rate`, `taxBreakdown[i].amount`; albarán valorado → `lines[0..n].amount`, `total`

#### Scenario: Importe de línea con formato inválido
- **DADO** (GIVEN) una factura válida salvo que `lines[1].amount` quedó ausente con una incidencia de formato por el texto `"12,5,0"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo en `lines[1].amount`: `FORMATO_INVALIDO` `ERROR`
- **Y** no hay ningún hallazgo `REGLA_NO_EVALUABLE`

#### Scenario: Dos importes de línea ausentes
- **DADO** (GIVEN) una factura con tres líneas cuyos importes son `100.00`, ausente y ausente, y `taxableBase` `150.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo `REGLA_NO_EVALUABLE` de la regla de suma de líneas, en `lines[1].amount`
- **Y** no hay hallazgo `SUMA_LINEAS_INCOHERENTE`

#### Scenario: Cuota de IVA ausente
- **DADO** (GIVEN) una factura válida con líneas `100.00` y `50.00`, `taxableBase` `150.00`, sin retención y `total` `181.50`, salvo que `taxBreakdown` es `[(150.00, 21, ausente)]`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay exactamente un hallazgo: `REGLA_NO_EVALUABLE` `WARNING` en `taxBreakdown[0].amount` (el de la regla de cuota y el de la regla del total se emiten una sola vez)
- **Y** no hay hallazgos `CUOTA_IVA_INCOHERENTE` ni `TOTAL_INCOHERENTE`
- **Y** la decisión es `VALID`

#### Scenario: Orden de entradas en la regla del total
- **DADO** (GIVEN) una factura válida con líneas `100.00` y `50.00`, `taxableBase` `150.00`, `taxBreakdown` `[(150.00, 21, ausente)]`, `withholding` con `base` `150.00`, `rate` `15` y `amount` ausente, y `total` `159.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) el aviso de la regla del total va en `taxBreakdown[0].amount`, no en `withholding.amount`
- **Y** hay exactamente un hallazgo en total: `REGLA_NO_EVALUABLE` `WARNING` en `taxBreakdown[0].amount`
- **Y** no hay hallazgos `CUOTA_IVA_INCOHERENTE` ni `TOTAL_INCOHERENTE`, y la decisión es `VALID`

### Requirement: Identificador fiscal con control válido
Todo `taxId` con valor (`issuer`, `recipient`, `supplier`, `customer`) DEBE (MUST) ser un DNI (8 cifras y letra),
un NIE (`X`, `Y` o `Z`, 7 cifras y letra) o un CIF (letra de organización, 7 cifras y carácter de control) con su
carácter de control correcto. Si no, se produce `NIF_INVALIDO` (`ERROR`) en esa ruta. Los identificadores
extranjeros no se reconocen y también dan `NIF_INVALIDO`.

#### Scenario: CIF con dígito de control válido
- **DADO** (GIVEN) una factura con `issuer.taxId` `"B12345674"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `NIF_INVALIDO` en `issuer.taxId`

#### Scenario: CIF con dígito de control incorrecto
- **DADO** (GIVEN) una factura con `issuer.taxId` `"B12345678"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `NIF_INVALIDO` `ERROR` en `issuer.taxId`

#### Scenario: DNI válido e inválido
- **DADO** (GIVEN) un albarán con `supplier.taxId` `"12345678Z"` y `customer.taxId` `"12345678A"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `NIF_INVALIDO` en `supplier.taxId`
- **Y** hay un hallazgo `NIF_INVALIDO` `ERROR` en `customer.taxId`

#### Scenario: NIE válido
- **DADO** (GIVEN) una factura con `recipient.taxId` `"X1234567L"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `NIF_INVALIDO` en `recipient.taxId`

#### Scenario: Formato no reconocido
- **DADO** (GIVEN) una factura con `recipient.taxId` `"FR12345678901"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `NIF_INVALIDO` `ERROR` en `recipient.taxId`

#### Scenario: NIF de cliente ausente
- **DADO** (GIVEN) un albarán con `customer.taxId` ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay ningún hallazgo en `customer.taxId`

### Requirement: Letras y carácter de control del CIF
Un CIF DEBE (MUST) empezar por una de las letras `A B C D E F G H J N P Q R S U V W`. `A`, `B`, `E` y `H` exigen
dígito de control; `N`, `P`, `Q`, `R`, `S` y `W` exigen letra de control (`JABCDEFGHI` según el dígito calculado);
`C`, `D`, `F`, `G`, `J`, `U` y `V` admiten ambos. Lo contrario produce `NIF_INVALIDO` (`ERROR`).

#### Scenario: CIF con letra inicial no admitida
- **DADO** (GIVEN) una factura con `recipient.taxId` `"I12345674"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `NIF_INVALIDO` `ERROR` en `recipient.taxId`

#### Scenario: CIF con letra de control válida
- **DADO** (GIVEN) una factura con `recipient.taxId` `"Q2826000H"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `NIF_INVALIDO` en `recipient.taxId`

#### Scenario: CIF que exige letra con dígito
- **DADO** (GIVEN) una factura con `recipient.taxId` `"Q28260008"`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `NIF_INVALIDO` `ERROR` en `recipient.taxId`

#### Scenario: Letra de organización que admite ambos
- **DADO** (GIVEN) una factura con `recipient.taxId` `"J12345674"` y un albarán con `customer.taxId` `"J1234567D"`
- **CUANDO** (WHEN) se validan
- **ENTONCES** (THEN) no hay hallazgo `NIF_INVALIDO` en ninguno de los dos

### Requirement: Vencimiento posterior o igual a la emisión
Si una factura tiene `issueDate` y `dueDate`, `dueDate` DEBE (MUST) ser igual o posterior a `issueDate`. Si no, se
produce `VENCIMIENTO_ANTERIOR_A_EMISION` (`ERROR`) en `dueDate`.

#### Scenario: Vencimiento el mismo día
- **DADO** (GIVEN) una factura con `issueDate` `2026-11-27` y `dueDate` `2026-11-27`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `VENCIMIENTO_ANTERIOR_A_EMISION`

#### Scenario: Vencimiento anterior
- **DADO** (GIVEN) una factura con `issueDate` `2026-11-27` y `dueDate` `2026-11-26`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `VENCIMIENTO_ANTERIOR_A_EMISION` `ERROR` en `dueDate`

### Requirement: Campos obligatorios del albarán
Un albarán DEBE (MUST) tener valor en `number`, `date` y `supplier.name`. Cada uno que falte DEBE producir
`CAMPO_OBLIGATORIO_AUSENTE` (`ERROR`) en su ruta.

#### Scenario: Falta la fecha del albarán
- **DADO** (GIVEN) un albarán con `number` `"ALB-0457"`, `supplier.name` `"Suministros Levante SL"`, una línea válida y `date` ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `CAMPO_OBLIGATORIO_AUSENTE` `ERROR` en `date`
- **Y** la decisión es `NEEDS_REVIEW`

### Requirement: Albarán con al menos una línea
Un albarán DEBE (MUST) tener al menos una línea. Si `lines` está vacía, se produce `SIN_LINEAS` (`ERROR`) en
`lines`.

#### Scenario: Albarán sin líneas
- **DADO** (GIVEN) un albarán con `number` `"ALB-0457"`, `date` `2026-11-03`, `supplier.name` `"Suministros Levante SL"` y `lines: []`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SIN_LINEAS` `ERROR` en `lines`

### Requirement: Cantidades de albarán positivas
Cada línea de albarán DEBE (MUST) tener `quantity` con valor mayor que 0. Una cantidad ausente produce
`CAMPO_OBLIGATORIO_AUSENTE` (`ERROR`) y una cantidad igual o menor que 0 produce `CANTIDAD_NO_POSITIVA` (`ERROR`),
ambos en `lines[i].quantity`.

#### Scenario: Cantidad cero
- **DADO** (GIVEN) un albarán con las líneas de cantidad `10` y `0`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `CANTIDAD_NO_POSITIVA` `ERROR` en `lines[1].quantity`

#### Scenario: Cantidad negativa
- **DADO** (GIVEN) un albarán con una línea de cantidad `-2`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `CANTIDAD_NO_POSITIVA` `ERROR` en `lines[0].quantity`

#### Scenario: Cantidad ausente
- **DADO** (GIVEN) un albarán con una línea `"Cemento 25 kg"` sin cantidad
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `CAMPO_OBLIGATORIO_AUSENTE` `ERROR` en `lines[0].quantity`

#### Scenario: Cantidad decimal positiva
- **DADO** (GIVEN) un albarán con una línea de cantidad `0.5`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgos en `lines[0].quantity`

### Requirement: Albarán valorado coherente con su total
Si un albarán es valorado y tiene `total`, la suma de `lines[*].amount` DEBE (MUST) ser igual a `total` con
tolerancia ±0,01 inclusive. Si no, se produce `SUMA_LINEAS_INCOHERENTE` (`ERROR`) en `total`. Un albarán valorado
sin `total` no evalúa esta regla.

#### Scenario: Albarán valorado coherente
- **DADO** (GIVEN) un albarán con líneas de importe `45.00` y `30.00` y `total` `75.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `SUMA_LINEAS_INCOHERENTE`

#### Scenario: Albarán valorado incoherente
- **DADO** (GIVEN) un albarán con líneas de importe `45.00` y `30.00` y `total` `80.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SUMA_LINEAS_INCOHERENTE` `ERROR` en `total`

#### Scenario: Albarán no valorado con total
- **DADO** (GIVEN) un albarán cuyas líneas no tienen `unitPrice` ni `amount` y con `total` `75.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgos `SUMA_LINEAS_INCOHERENTE` ni `REGLA_NO_EVALUABLE`

#### Scenario: Albarán valorado sin total
- **DADO** (GIVEN) un albarán con líneas de importe `45.00` y `30.00` y `total` ausente
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgos `SUMA_LINEAS_INCOHERENTE` ni `REGLA_NO_EVALUABLE`

#### Scenario: Albarán valorado con un importe de línea ausente
- **DADO** (GIVEN) un albarán con líneas de importe `45.00` y ausente y `total` `75.00`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `REGLA_NO_EVALUABLE` `WARNING` en `lines[1].amount`

### Requirement: Respaldo de cada campo con su cita
Todo campo con valor DEBE (MUST) tener una `quote` no vacía que aparezca en el texto de su `page`, comparando ambos
textos tras pasarlos a minúsculas y reducir cualquier secuencia de espacios en blanco (incluidos saltos de línea,
tabuladores y espacios duros) a un espacio. Si no, se produce `SIN_RESPALDO` (`ERROR`) en su ruta. Los campos cuya ruta
se indica al validar como corregida por una persona NO DEBEN producir `SIN_RESPALDO`.

#### Scenario: Cita presente con distinto espaciado y mayúsculas
- **DADO** (GIVEN) el texto de la página 1 `"FACTURA Nº F-2026/001\nTOTAL      181,50 €"`
- **Y** el campo `total` `{ value: 181.50, page: 1, quote: "total 181,50 €" }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `SIN_RESPALDO` en `total`

#### Scenario: Cita que no está en la página
- **DADO** (GIVEN) el texto de la página 1 `"FACTURA Nº F-2026/001\nTOTAL 181,50 €"`
- **Y** el campo `total` `{ value: 181.50, page: 1, quote: "TOTAL 180,00 €" }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SIN_RESPALDO` `ERROR` en `total`
- **Y** la decisión es `NEEDS_REVIEW`

#### Scenario: Cita en otra página
- **DADO** (GIVEN) el texto por página `{1: "FACTURA Nº F-2026/001", 2: "TOTAL 181,50 €"}`
- **Y** el campo `total` `{ value: 181.50, page: 1, quote: "TOTAL 181,50 €" }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SIN_RESPALDO` `ERROR` en `total`

#### Scenario: Valor sin cita
- **DADO** (GIVEN) el campo `issuer.name` `{ value: "Suministros Levante SL", page: 1, quote: null }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SIN_RESPALDO` `ERROR` en `issuer.name`

#### Scenario: Cita en blanco
- **DADO** (GIVEN) el campo `issuer.name` `{ value: "Suministros Levante SL", page: 1, quote: "   " }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SIN_RESPALDO` `ERROR` en `issuer.name`

#### Scenario: Página inexistente
- **DADO** (GIVEN) un documento de 2 páginas y el campo `number` `{ value: "F-2026/001", page: 3, quote: "F-2026/001" }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SIN_RESPALDO` `ERROR` en `number`

#### Scenario: Valor sin página
- **DADO** (GIVEN) el campo `number` `{ value: "F-2026/001", page: null, quote: "F-2026/001" }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) hay un hallazgo `SIN_RESPALDO` `ERROR` en `number`

#### Scenario: Campo ausente no necesita cita
- **DADO** (GIVEN) el campo `dueDate` `{ value: null, page: null, quote: null }`
- **CUANDO** (WHEN) se valida
- **ENTONCES** (THEN) no hay hallazgo `SIN_RESPALDO` en `dueDate`

#### Scenario: Campo corregido por una persona
- **DADO** (GIVEN) una factura válida, salvo que `total` es `{ value: 181.50, page: null, quote: null }` y `number` es
  `{ value: "F-2026/001", page: null, quote: null }`
- **CUANDO** (WHEN) se valida con las rutas corregidas `{total}`, y otra vez sin rutas corregidas
- **ENTONCES** (THEN) con `{total}` hay exactamente un hallazgo: `SIN_RESPALDO` en `number`
- **Y** sin rutas corregidas hay exactamente dos: `SIN_RESPALDO` en `number` y en `total`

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
