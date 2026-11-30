## ADDED Requirements

### Requirement: Texto en blanco equivale a campo ausente
Si el valor bruto de un campo hoja es una cadena vacía o formada solo por espacios en blanco (espacio, tabulador,
salto de línea, retorno de carro, U+00A0, U+202F y el resto de caracteres que `Character.isWhitespace` reconoce), la
normalización DEBE (MUST) dejar el campo ausente aunque traiga página o cita, y NO DEBE registrar incidencia de
formato. Una cadena con algún otro carácter NO DEBE considerarse en blanco; los campos de texto libre la conservan
tal cual, sin recortar.

#### Scenario: Número de factura vacío con evidencia
- **DADO** (GIVEN) una salida bruta de factura con `number` `{ value: "", page: 1, quote: "Factura nº" }` y el resto de campos válidos
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `number` es `{ value: null, page: null, quote: null }`
- **Y** no se registra ninguna incidencia de formato

#### Scenario: Número de factura con solo espacios
- **DADO** (GIVEN) una salida bruta de factura con `number` `{ value: "   ", page: 1, quote: "FACTURA Nº F-2026/001" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `number` es un campo ausente y no se registra ninguna incidencia de formato

#### Scenario: Espacio y tabulador en un campo opcional
- **DADO** (GIVEN) una salida bruta de factura con `series` `{ value: " \t", page: 1, quote: "Serie:" }` (un espacio seguido de un tabulador)
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `series` es un campo ausente y no se registra ninguna incidencia de formato

#### Scenario: Solo espacios duros
- **DADO** (GIVEN) una salida bruta de factura con `paymentMethod` `{ value: "\u00A0\u202F", page: 1, quote: "Forma de pago:" }` (un espacio duro U+00A0 seguido de un espacio estrecho U+202F)
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `paymentMethod` es un campo ausente y no se registra ninguna incidencia de formato

#### Scenario: Campos de fecha, importe, porcentaje y moneda en blanco
- **DADO** (GIVEN) una salida bruta de factura con `issueDate` `{ value: "", page: 1, quote: "Fecha:" }`, `total` `{ value: "   ", page: 1, quote: "TOTAL" }`, `taxBreakdown[0].rate` `{ value: " \t", page: 1, quote: "IVA" }` y `currency` `{ value: "\u00A0", page: 1, quote: "Moneda:" }`, y `taxableBase` `"150,00"` (`\t` es un tabulador y `\u00A0` un espacio duro)
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issueDate`, `total`, `taxBreakdown[0].rate` y `currency` son campos ausentes
- **Y** no se registra ninguna incidencia de formato
- **Y** `taxableBase.value` es `150.00`

#### Scenario: Campos del albarán en blanco
- **DADO** (GIVEN) una salida bruta de albarán con `carrier` `{ value: "  ", page: 1, quote: "Transportista:" }`, `lines[0].quantity` `{ value: "", page: 1, quote: "Cant." }` y `packageCount` `{ value: "\t", page: 1, quote: "Bultos:" }` (`\t` es un tabulador)
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `carrier`, `lines[0].quantity` y `packageCount` son campos ausentes
- **Y** no se registra ninguna incidencia de formato

#### Scenario: Firma de recepción como cadena en blanco
- **DADO** (GIVEN) una salida bruta de albarán con `receiptSignaturePresent` `{ value: "", page: 1, quote: "Firma:" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `receiptSignaturePresent` es un campo ausente y no se registra ninguna incidencia de formato

#### Scenario: Valor en blanco con página no válida
- **DADO** (GIVEN) una salida bruta de factura con `number` `{ value: "  ", page: 0, quote: "Factura nº" }`
- **CUANDO** (WHEN) se normaliza, y se repite con `number` `{ value: "", page: "x", quote: 5 }` (página no entera y cita no textual)
- **ENTONCES** (THEN) en ambos casos `number` es un campo ausente
- **Y** no se registra ninguna incidencia de formato y la normalización no falla

#### Scenario: Texto con contenido se conserva sin recortar
- **DADO** (GIVEN) una salida bruta de factura con `issuer.name` `{ value: " Empresa Ejemplo SL ", page: 1, quote: "Empresa Ejemplo SL" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issuer.name` es `{ value: " Empresa Ejemplo SL ", page: 1, quote: "Empresa Ejemplo SL" }`
- **Y** no se registra ninguna incidencia de formato

#### Scenario: Importe con contenido no numérico sigue siendo incidencia
- **DADO** (GIVEN) una salida bruta de factura con `total` `{ value: " - ", page: 1, quote: "TOTAL -" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `total` es un campo ausente
- **Y** se registra una incidencia de formato en `total` con el texto original `" - "`, página `1` y cita `"TOTAL -"`

## MODIFIED Requirements

### Requirement: Normalización de identificadores fiscales
Los campos `taxId` DEBEN (MUST) normalizarse a mayúsculas, quitando espacios, guiones, puntos y, después, el prefijo
de país `ES` si lo lleva. Un `taxId` en blanco desde el origen queda ausente sin incidencia; si queda vacío solo tras
esa limpieza (por ejemplo `"ES"` o `"-"`), DEBE quedar ausente con una incidencia de formato. La normalización NO
DEBE comprobar el dígito de control; eso corresponde a la validación.

#### Scenario: NIF con guion y minúsculas
- **DADO** (GIVEN) el texto de NIF `"b-1234.567 4"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `"B12345674"`

#### Scenario: NIF-IVA con prefijo ES
- **DADO** (GIVEN) el texto de NIF `"ESB12345674"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `"B12345674"`

#### Scenario: Prefijo ES con espacio y minúsculas
- **DADO** (GIVEN) el texto de NIF `"es 12345678-z"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `"12345678Z"`

#### Scenario: Identificador extranjero se conserva
- **DADO** (GIVEN) el texto de NIF `"FR12345678901"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `"FR12345678901"` y no se registra incidencia de formato

#### Scenario: NIF con control incorrecto se conserva
- **DADO** (GIVEN) el texto de NIF `"B12345678"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `"B12345678"` y no se registra ninguna incidencia de formato

#### Scenario: NIF en blanco desde el origen
- **DADO** (GIVEN) una salida bruta de factura con `issuer.taxId` `{ value: "  ", page: 1, quote: "NIF" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issuer.taxId` es un campo ausente
- **Y** no se registra ninguna incidencia de formato

#### Scenario: NIF reducido al prefijo de país
- **DADO** (GIVEN) una salida bruta de factura con `issuer.taxId` `{ value: "ES", page: 1, quote: "NIF ES" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issuer.taxId` es un campo ausente
- **Y** se registra una incidencia de formato en `issuer.taxId` con el texto original `"ES"`, página `1` y cita `"NIF ES"`

#### Scenario: NIF formado solo por separadores
- **DADO** (GIVEN) una salida bruta de albarán con `customer.taxId` `{ value: " - ", page: 1, quote: "CIF: -" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `customer.taxId` es un campo ausente
- **Y** se registra una incidencia de formato en `customer.taxId` con el texto original `" - "`

### Requirement: Incidencias de formato
Cuando un valor bruto no se puede normalizar, el resultado DEBE (MUST) dejar el campo ausente y registrar una
incidencia de formato con la ruta del campo (por ejemplo `lines[1].amount`), el texto original, la página y la
cita brutas. Si el campo bruto es un objeto cuyo `value` es nulo o una cadena en blanco, NO DEBE producir incidencia:
el campo queda ausente. La normalización
NO DEBE detenerse: el resto de campos se normaliza igualmente.

#### Scenario: Incidencia en una línea
- **DADO** (GIVEN) una salida bruta de factura con `lines[1].amount` `{ value: "12,5,0", page: 1, quote: "12,5,0" }` y el resto de campos válidos
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `lines[1].amount` es un campo ausente
- **Y** hay exactamente una incidencia de formato: ruta `lines[1].amount`, texto `"12,5,0"`, página `1`, cita `"12,5,0"`
- **Y** `lines[0].amount` conserva su valor normalizado

#### Scenario: Página bruta no válida
- **DADO** (GIVEN) una salida bruta de factura con `number` `{ value: "F-2026/001", page: 0, quote: "F-2026/001" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `number` queda ausente y se registra una incidencia de formato en `number` con página `0`
- **Y** la normalización no falla

#### Scenario: Valor bruto nulo con evidencia
- **DADO** (GIVEN) una salida bruta de factura con `dueDate` `{ value: null, page: 2, quote: "Vencimiento:" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `dueDate` es `{ value: null, page: null, quote: null }` y no se registra incidencia

#### Scenario: Campo bruto que no es un objeto
- **DADO** (GIVEN) una salida bruta de factura con `number` como cadena suelta `""` en lugar de un objeto `{ value, page, quote }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `number` es un campo ausente
- **Y** se registra una incidencia de formato en `number` con el texto original igual a la cadena JSON tal cual (dos comillas: `""`), página `null` y cita `null`
