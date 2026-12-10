# extraction-schema Specification

## Purpose

Define el contrato del resultado de extracción de facturas y albaranes: la forma de cada campo con su evidencia
(`{ value, page, quote }`), los campos de cada tipo de documento, la normalización de valores, los esquemas JSON de
la salida bruta y el contrato del extractor, de forma independiente de cualquier proveedor de LLM.

## Requirements

### Requirement: Forma de un campo extraído
Cada campo hoja del resultado DEBE (MUST) tener la forma `{ value, page, quote }`: `value` es el valor normalizado,
`page` es el número de página (empezando en 1) donde aparece y `quote` es el fragmento literal del documento que lo
respalda. Un campo ausente DEBE tener `value`, `page` y `quote` a `null`.

#### Scenario: Campo presente con evidencia
- **DADO** (GIVEN) el número de factura `"F-2026/001"` encontrado en la página 1 con la cita `"Factura nº F-2026/001"`
- **CUANDO** (WHEN) se construye el campo
- **ENTONCES** (THEN) el campo es `{ value: "F-2026/001", page: 1, quote: "Factura nº F-2026/001" }`

#### Scenario: Campo ausente
- **DADO** (GIVEN) una factura sin fecha de vencimiento
- **CUANDO** (WHEN) se construye el campo `dueDate`
- **ENTONCES** (THEN) el campo es `{ value: null, page: null, quote: null }`

#### Scenario: Valor nulo con evidencia rechazado
- **DADO** (GIVEN) un campo con `value: null`, `page: 2` y `quote: "Vencimiento:"`
- **CUANDO** (WHEN) se intenta construir el campo
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido

#### Scenario: Página no positiva rechazada
- **DADO** (GIVEN) un campo con `value: "F-2026/001"`, `page: 0` y `quote: "F-2026/001"`
- **CUANDO** (WHEN) se intenta construir el campo
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido

### Requirement: Cualquier campo puede llegar ausente
El contrato de extracción NO DEBE (MUST NOT) rechazar un resultado porque le falte un campo: cualquier campo hoja
puede llegar ausente y las listas pueden llegar vacías. Qué campos son obligatorios lo define únicamente la
validación (capacidad `field-validation`).

#### Scenario: Factura sin número se normaliza
- **DADO** (GIVEN) una salida bruta de factura con `number` `{ value: null, page: null, quote: null }` y `total` `"181,50"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) la normalización no falla, `number` es un campo ausente y `total.value` es `181.50`
- **Y** no se registra ninguna incidencia de formato

### Requirement: Los campos ausentes no se infieren
La normalización NO DEBE (MUST NOT) completar ni deducir campos ausentes a partir de otros campos, del contexto o de
valores por defecto. Un campo que llega sin valor en la salida bruta DEBE quedar ausente en el resultado normalizado.

#### Scenario: Moneda no deducida del símbolo del importe
- **DADO** (GIVEN) una salida bruta de factura con `total` `{ value: "181,50 €", page: 1, quote: "TOTAL 181,50 €" }` y `currency` `{ value: null, page: null, quote: null }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `total.value` es `181.50`
- **Y** `currency.value` es `null`

#### Scenario: Vencimiento no calculado
- **DADO** (GIVEN) una salida bruta de factura con `issueDate` `"27/11/2026"`, `paymentMethod` `"Transferencia a 30 días"` y `dueDate` ausente
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `dueDate.value` es `null`

#### Scenario: Base imponible no calculada a partir de las líneas
- **DADO** (GIVEN) una salida bruta de factura con líneas de importe `"100,00"` y `"50,00"` y `taxableBase` ausente
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `taxableBase.value` es `null`

### Requirement: Campos de cabecera de la factura
El resultado de factura DEBE (MUST) contener los campos `number`, `series`, `issueDate`, `dueDate`, `taxableBase`,
`total`, `currency` y `paymentMethod`, además de las partes, las líneas y los impuestos definidos en los requisitos
siguientes.

#### Scenario: Cabecera completa
- **DADO** (GIVEN) la salida bruta de factura con `number` `"001"`, `series` `"F-2026"`, `issueDate` `"27/11/2026"`, `dueDate` `"27/12/2026"`, `taxableBase` `"150,00"`, `total` `"181,50"`, `currency` `"EUR"` y `paymentMethod` `"Transferencia"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) los valores son `number` `"001"`, `series` `"F-2026"`, `issueDate` `2026-11-27`, `dueDate` `2026-12-27`, `taxableBase` `150.00`, `total` `181.50`, `currency` `"EUR"` y `paymentMethod` `"Transferencia"`

#### Scenario: Cabecera mínima
- **DADO** (GIVEN) la salida bruta de factura en la que solo traen valor `number`, `issueDate`, `taxableBase`, `total` y el emisor
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `series`, `dueDate`, `currency` y `paymentMethod` son campos ausentes
- **Y** la normalización no falla (la obligatoriedad se comprueba en la validación)

### Requirement: Emisor y receptor de la factura
La factura DEBE (MUST) contener las partes `issuer` (emisor) y `recipient` (receptor), cada una con los campos
`name`, `taxId` (NIF/CIF/NIE) y `address`.

#### Scenario: Partes completas
- **DADO** (GIVEN) una salida bruta con `issuer.name` `"Suministros Levante SL"`, `issuer.taxId` `"B-12345674"`, `issuer.address` `"C/ Mayor 1, Valencia"`, `recipient.name` `"Talleres Norte SA"` y `recipient.taxId` `"A87654323"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issuer.taxId.value` es `"B12345674"` y `recipient.taxId.value` es `"A87654323"`
- **Y** `issuer.name.value` es `"Suministros Levante SL"` y `recipient.address` es un campo ausente

### Requirement: Líneas de la factura
La factura DEBE (MUST) contener una lista `lines`, posiblemente vacía, en la que cada línea tiene `description`,
`quantity`, `unitPrice` y `amount`. Las líneas DEBEN conservar el orden del documento.

#### Scenario: Dos líneas en orden
- **DADO** (GIVEN) una salida bruta con las líneas `("Tornillos M6", "100", "1,00", "100,00")` y `("Tuercas M6", "50", "1,00", "50,00")`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `lines[0]` es `description` `"Tornillos M6"`, `quantity` `100`, `unitPrice` `1.00`, `amount` `100.00`
- **Y** `lines[1]` es `description` `"Tuercas M6"`, `quantity` `50`, `unitPrice` `1.00`, `amount` `50.00`

#### Scenario: Factura sin líneas
- **DADO** (GIVEN) una salida bruta de factura con `lines: []`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `lines` es una lista vacía

### Requirement: Impuestos de la factura
La factura DEBE (MUST) contener una lista `taxBreakdown`, posiblemente vacía, con una entrada por tipo de IVA
(`base`, `rate`, `amount`), y un bloque `withholding` (retención de IRPF) con `base`, `rate` y `amount`.

#### Scenario: Varios tipos de IVA
- **DADO** (GIVEN) una salida bruta con `taxBreakdown` `[("100,00", "21 %", "21,00"), ("50,00", "10%", "5,00")]`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `taxBreakdown` tiene 2 entradas: `(100.00, 21, 21.00)` y `(50.00, 10, 5.00)`

#### Scenario: Retención de IRPF
- **DADO** (GIVEN) una salida bruta con `withholding` `("150,00", "15%", "22,50")`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `withholding.base.value` es `150.00`, `withholding.rate.value` es `15` y `withholding.amount.value` es `22.50`

#### Scenario: Sin retención
- **DADO** (GIVEN) una salida bruta de factura sin retención
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `withholding.base`, `withholding.rate` y `withholding.amount` son campos ausentes

### Requirement: Campos de cabecera del albarán
El resultado de albarán DEBE (MUST) contener `number`, `date`, `deliveryAddress`, `orderReference`,
`relatedInvoiceNumber`, `carrier`, `packageCount` (entero), `totalWeight` (decimal), `weightUnit`,
`receiptSignaturePresent`, `total` y `currency`.

#### Scenario: Cabecera completa del albarán
- **DADO** (GIVEN) una salida bruta de albarán con `number` `"ALB-0457"`, `date` `"03/11/2026"`, `orderReference` `"PED-88"`, `relatedInvoiceNumber` `"F-2026/001"`, `carrier` `"Transportes Rápidos SL"`, `packageCount` `"3"`, `totalWeight` `"12,5"`, `weightUnit` `"kg"` y `receiptSignaturePresent` `true`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `date.value` es `2026-11-03`, `packageCount.value` es `3`, `totalWeight.value` es `12.5`, `weightUnit.value` es `"kg"` y `receiptSignaturePresent.value` es `true`

#### Scenario: Número de bultos no entero
- **DADO** (GIVEN) una salida bruta de albarán con `packageCount` `"2,5"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `packageCount` queda ausente
- **Y** se registra una incidencia de formato en `packageCount` con el texto original `"2,5"`

### Requirement: Firma de recepción solo afirmativa
`receiptSignaturePresent` DEBE (MUST) valer `true` (respaldado por una cita, por ejemplo `"Recibí conforme"`) o
quedar ausente. NO DEBE inferirse `false`: si la salida bruta trae `false`, el campo queda ausente y se registra una
incidencia de formato.

#### Scenario: Firma presente con cita
- **DADO** (GIVEN) una salida bruta de albarán con `receiptSignaturePresent` `{ value: true, page: 1, quote: "Recibí conforme" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `receiptSignaturePresent` es `{ value: true, page: 1, quote: "Recibí conforme" }`

#### Scenario: Firma sin información
- **DADO** (GIVEN) una salida bruta de albarán con `receiptSignaturePresent` `{ value: null, page: null, quote: null }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `receiptSignaturePresent` es un campo ausente y no se registra incidencia

#### Scenario: El extractor entrega false
- **DADO** (GIVEN) una salida bruta de albarán con `receiptSignaturePresent` `{ value: false, page: 1, quote: "Firma:" }`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `receiptSignaturePresent` queda ausente
- **Y** se registra una incidencia de formato en `receiptSignaturePresent` con el valor original `false`, página `1` y cita `"Firma:"`

### Requirement: Proveedor y cliente del albarán
El albarán DEBE (MUST) contener las partes `supplier` (proveedor) y `customer` (cliente), cada una con `name` y
`taxId`.

#### Scenario: Cliente sin NIF
- **DADO** (GIVEN) una salida bruta de albarán con `supplier.name` `"Suministros Levante SL"`, `supplier.taxId` `"B12345674"`, `customer.name` `"Obra C/ Sol 4"` y `customer.taxId` ausente
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `customer.name.value` es `"Obra C/ Sol 4"` y `customer.taxId` es un campo ausente

### Requirement: Líneas del albarán
El albarán DEBE (MUST) contener una lista `lines` en la que cada línea tiene `articleCode`, `description`,
`quantity`, `unit`, `unitPrice` y `amount`. Un albarán es valorado si al menos una línea tiene `unitPrice` o
`amount`.

#### Scenario: Albarán no valorado
- **DADO** (GIVEN) una salida bruta de albarán con la línea `articleCode` `"TM6"`, `description` `"Tornillos M6"`, `quantity` `"100"`, `unit` `"ud"` y sin precio ni importe
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `lines[0].quantity.value` es `100` y `lines[0].unitPrice` y `lines[0].amount` son campos ausentes
- **Y** el albarán no es valorado

#### Scenario: Albarán valorado
- **DADO** (GIVEN) una salida bruta de albarán con la línea `description` `"Cemento 25 kg"`, `quantity` `"10"`, `unitPrice` `"4,50"` y `amount` `"45,00"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `lines[0].amount.value` es `45.00`
- **Y** el albarán es valorado

### Requirement: Normalización de fechas
Las fechas DEBEN (MUST) normalizarse a ISO-8601 (`yyyy-MM-dd`). Se aceptan `d/M/yyyy`, `d-M-yyyy`, `d.M.yyyy` (día
primero), `yyyy-MM-dd` y `d de <mes> de yyyy` con el mes en español, sin distinguir mayúsculas. Un año de dos
dígitos, otro formato o una fecha inexistente NO DEBE normalizarse y DEBE producir una incidencia de formato.

#### Scenario: Fecha con barras
- **DADO** (GIVEN) el texto de fecha `"27/11/2026"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `2026-11-27`

#### Scenario: Fecha con un dígito y guiones
- **DADO** (GIVEN) el texto de fecha `"3-1-2026"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `2026-01-03`

#### Scenario: Fecha ya en ISO
- **DADO** (GIVEN) el texto de fecha `"2026-11-27"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `2026-11-27`

#### Scenario: Fecha con el mes en texto
- **DADO** (GIVEN) el texto de fecha `"27 de noviembre de 2026"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `2026-11-27`

#### Scenario: Fecha con el mes en texto y mayúsculas
- **DADO** (GIVEN) el texto de fecha `"3 de MARZO de 2026"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `2026-03-03`

#### Scenario: Mes en otro idioma
- **DADO** (GIVEN) el texto de fecha `"27 November 2026"` en el campo `issueDate`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issueDate` queda ausente y se registra una incidencia de formato en `issueDate`

#### Scenario: Fecha inexistente
- **DADO** (GIVEN) el texto de fecha `"31/02/2026"` en el campo `issueDate`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issueDate` queda ausente
- **Y** se registra una incidencia de formato en `issueDate` con el texto original `"31/02/2026"`

#### Scenario: Año de dos dígitos
- **DADO** (GIVEN) el texto de fecha `"27/11/26"` en el campo `issueDate`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `issueDate` queda ausente y se registra una incidencia de formato en `issueDate`

### Requirement: Normalización de importes y cantidades
Importes, cantidades y pesos DEBEN (MUST) normalizarse a decimal exacto, sin coma flotante. Se aceptan coma o
punto decimal; punto, coma o espacio como separador de miles en grupos de 3 cifras (el espacio, incluidos U+00A0 y
U+202F, siempre es de miles); signo `-` inicial, y `€` o un código ISO 4217 delante o detrás, que se descarta sin
deducir moneda. Lo demás produce una incidencia de formato.

#### Scenario: Formato español con miles
- **DADO** (GIVEN) el texto de importe `"1.250,50"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `1250.50`

#### Scenario: Formato anglosajón con miles
- **DADO** (GIVEN) el texto de importe `"1,250.50"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `1250.50`

#### Scenario: Espacio como separador de miles y símbolo de euro
- **DADO** (GIVEN) el texto de importe `"1 250,50 €"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `1250.50`

#### Scenario: Espacio como único separador
- **DADO** (GIVEN) el texto de importe `"1 250"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `1250`

#### Scenario: Espacio duro como separador de miles
- **DADO** (GIVEN) el texto de importe `"1\u00A0250,50"` (con un espacio duro U+00A0 entre `1` y `250`)
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `1250.50`

#### Scenario: Grupo de miles con espacio mal formado
- **DADO** (GIVEN) el texto de importe `"12 50,00"` en el campo `total`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `total` queda ausente y se registra una incidencia de formato en `total`

#### Scenario: Importe con código de moneda pegado
- **DADO** (GIVEN) una salida bruta de factura con `total` `"181,50 EUR"` y `currency` ausente
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `total.value` es `181.50`
- **Y** `currency.value` es `null`

#### Scenario: Importe con símbolo de euro pegado
- **DADO** (GIVEN) el texto de importe `"181,50€"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `181.50`

#### Scenario: Importe con texto no monetario
- **DADO** (GIVEN) el texto de importe `"181,50 aprox."` en el campo `total`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `total` queda ausente y se registra una incidencia de formato en `total`

#### Scenario: Varios separadores de miles
- **DADO** (GIVEN) el texto de importe `"1.250.000"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `1250000`

#### Scenario: Coma decimal sin miles
- **DADO** (GIVEN) el texto de cantidad `"2,5"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `2.5`

#### Scenario: Precio con tres decimales y parte entera cero
- **DADO** (GIVEN) el texto de precio unitario `"0,125"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `0.125`

#### Scenario: Separador único ambiguo
- **DADO** (GIVEN) el texto de importe `"1.250"` en el campo `total`, con un único separador seguido de exactamente 3 cifras y parte entera distinta de `0`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `total` queda ausente
- **Y** se registra una incidencia de formato en `total` con el texto original `"1.250"`

#### Scenario: Grupo de miles mal formado
- **DADO** (GIVEN) el texto de importe `"1.25,50"` en el campo `taxableBase`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `taxableBase` queda ausente y se registra una incidencia de formato en `taxableBase`

#### Scenario: Importe negativo
- **DADO** (GIVEN) el texto de importe `"-50,00"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `-50.00`

### Requirement: Normalización de porcentajes
Los tipos impositivos (`rate`) DEBEN (MUST) normalizarse a decimal exacto expresado en tanto por ciento, aceptando
el símbolo `%` con o sin espacio y coma o punto decimal.

#### Scenario: Porcentaje con símbolo y espacio
- **DADO** (GIVEN) el texto de tipo `"21 %"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `21`

#### Scenario: Porcentaje con decimales
- **DADO** (GIVEN) el texto de tipo `"5,2%"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es el decimal `5.2`

#### Scenario: Porcentaje no numérico
- **DADO** (GIVEN) el texto de tipo `"exento"` en `taxBreakdown[0].rate`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `taxBreakdown[0].rate` queda ausente y se registra una incidencia de formato en `taxBreakdown[0].rate`

### Requirement: Normalización de la moneda
La moneda DEBE (MUST) normalizarse a un código ISO 4217 de tres letras en mayúsculas. Se acepta un código ISO
válido en cualquier combinación de mayúsculas y minúsculas y el símbolo `€` como `EUR`. Cualquier otro valor produce
una incidencia de formato. Si la moneda no consta, NO DEBE asignarse ninguna por defecto.

#### Scenario: Código en minúsculas
- **DADO** (GIVEN) el texto de moneda `"eur"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `"EUR"`

#### Scenario: Símbolo del euro
- **DADO** (GIVEN) el texto de moneda `"€"`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) el valor es `"EUR"`

#### Scenario: Símbolo ambiguo
- **DADO** (GIVEN) el texto de moneda `"$"` en `currency`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `currency` queda ausente y se registra una incidencia de formato en `currency` con el texto original `"$"`

#### Scenario: Código inexistente
- **DADO** (GIVEN) el texto de moneda `"EUX"` en `currency`
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `currency` queda ausente y se registra una incidencia de formato en `currency`

#### Scenario: Moneda no consta
- **DADO** (GIVEN) una salida bruta con `currency` ausente
- **CUANDO** (WHEN) se normaliza
- **ENTONCES** (THEN) `currency.value` es `null`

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

### Requirement: Esquemas JSON de la salida bruta
El sistema DEBE (MUST) incluir un esquema JSON (draft 2020-12) por tipo de documento soportado, factura y albarán,
que describe la salida bruta: cada campo hoja es un objeto con exactamente `value`, `page` y `quote` (todos
obligatorios y anulables, con `page` ≥ 1) y no admite propiedades adicionales. Los valores son texto, salvo
`receiptSignaturePresent`, que solo admite `true` o `null`.

#### Scenario: Salida bruta de factura válida
- **DADO** (GIVEN) una salida bruta de factura completa con `total` `{ value: "181,50", page: 1, quote: "TOTAL 181,50" }`
- **CUANDO** (WHEN) se valida contra el esquema de factura
- **ENTONCES** (THEN) la validación no da errores

#### Scenario: Campo sin la clave quote
- **DADO** (GIVEN) una salida bruta de factura cuyo `total` es `{ value: "181,50", page: 1 }`
- **CUANDO** (WHEN) se valida contra el esquema de factura
- **ENTONCES** (THEN) la validación da un error en `total` por falta de `quote`

#### Scenario: Propiedad no prevista
- **DADO** (GIVEN) una salida bruta de albarán con una propiedad raíz adicional `"iban"`
- **CUANDO** (WHEN) se valida contra el esquema de albarán
- **ENTONCES** (THEN) la validación da un error por propiedad adicional `iban`

#### Scenario: Página cero
- **DADO** (GIVEN) una salida bruta de albarán con `number` `{ value: "ALB-0457", page: 0, quote: "ALB-0457" }`
- **CUANDO** (WHEN) se valida contra el esquema de albarán
- **ENTONCES** (THEN) la validación da un error en `number.page`

#### Scenario: Firma con valor false
- **DADO** (GIVEN) una salida bruta de albarán con `receiptSignaturePresent` `{ value: false, page: 1, quote: "Firma:" }`
- **CUANDO** (WHEN) se valida contra el esquema de albarán
- **ENTONCES** (THEN) la validación da un error en `receiptSignaturePresent.value`

#### Scenario: Esquema y modelo alineados
- **DADO** (GIVEN) el esquema de cada tipo de documento y su resultado normalizado
- **CUANDO** (WHEN) se comparan las rutas de los campos hoja del esquema con las rutas de los campos `{ value, page, quote }` del resultado
- **ENTONCES** (THEN) el conjunto de rutas es idéntico
- **Y** quedan fuera de la comparación los metadatos de la extracción, las incidencias de formato y el atributo calculado «es valorado» del albarán

### Requirement: Contrato del extractor de documentos
El extractor DEBE (MUST) recibir el tipo de documento (`INVOICE` o `DELIVERY_NOTE`) y el texto por página (mapa no
vacío de número de página ≥ 1 a texto) y devolver el resultado normalizado de ese tipo con sus incidencias de
formato y sus metadatos opcionales. NO DEBE aceptar el tipo `UNSUPPORTED` ni un texto por página vacío.

#### Scenario: Extracción de factura con el extractor falso
- **DADO** (GIVEN) un extractor falso configurado con la salida bruta de la factura `F-2026/001`
- **CUANDO** (WHEN) se le pide extraer el tipo `INVOICE` con el texto `{1: "FACTURA Nº F-2026/001 ..."}`
- **ENTONCES** (THEN) devuelve un resultado de factura con `number.value` `"F-2026/001"`

#### Scenario: Tipo no soportado rechazado
- **DADO** (GIVEN) un extractor de documentos
- **CUANDO** (WHEN) se le pide extraer el tipo `UNSUPPORTED`
- **ENTONCES** (THEN) la petición falla con un error de argumento inválido antes de producir ningún resultado

#### Scenario: Texto por página vacío rechazado
- **DADO** (GIVEN) un extractor de documentos
- **CUANDO** (WHEN) se le pide extraer el tipo `INVOICE` con un texto por página vacío `{}`
- **ENTONCES** (THEN) la petición falla con un error de argumento inválido

#### Scenario: Número de página no válido rechazado
- **DADO** (GIVEN) un extractor de documentos
- **CUANDO** (WHEN) se le pide extraer el tipo `DELIVERY_NOTE` con el texto `{0: "ALBARÁN ALB-0457"}`
- **ENTONCES** (THEN) la petición falla con un error de argumento inválido

### Requirement: Metadatos de la extracción
El resultado de extracción DEBE (MUST) poder llevar metadatos opcionales: proveedor, modelo exacto, versión de
prompt, tokens de entrada y de salida (enteros ≥ 0), latencia en milisegundos (≥ 0) y coste estimado en USD (decimal
≥ 0, anulable). Si están presentes, proveedor, modelo y versión de prompt NO DEBEN ser nulos ni estar en blanco.

#### Scenario: El extractor falso no aporta metadatos
- **DADO** (GIVEN) un extractor falso configurado con la salida bruta de la factura `F-2026/001`
- **CUANDO** (WHEN) se le pide extraer el tipo `INVOICE`
- **ENTONCES** (THEN) el resultado no tiene metadatos

#### Scenario: Metadatos completos
- **DADO** (GIVEN) los metadatos proveedor `"anthropic"`, modelo `"modelo-de-prueba"`, versión de prompt `"invoice/v1"`, tokens `1200` y `350`, latencia `2300` ms y coste `0.0123`
- **CUANDO** (WHEN) se adjuntan a un resultado de factura
- **ENTONCES** (THEN) el resultado devuelve exactamente esos valores

#### Scenario: Tokens negativos rechazados
- **DADO** (GIVEN) unos metadatos con tokens de entrada `-1`
- **CUANDO** (WHEN) se intentan construir
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido

#### Scenario: Modelo en blanco rechazado
- **DADO** (GIVEN) unos metadatos con proveedor `"anthropic"` y modelo `""`
- **CUANDO** (WHEN) se intentan construir
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido

#### Scenario: Versión de prompt nula o en blanco rechazada
- **DADO** (GIVEN) unos metadatos con proveedor `"anthropic"`, modelo `"modelo-de-prueba"` y versión de prompt `null` o `"  "`
- **CUANDO** (WHEN) se intentan construir
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en ambos casos

#### Scenario: Coste estimado negativo rechazado
- **DADO** (GIVEN) unos metadatos válidos salvo el coste estimado `-0.01`
- **CUANDO** (WHEN) se intentan construir
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido

### Requirement: Independencia del proveedor de LLM
El contrato de extracción, la normalización y la validación NO DEBEN (MUST NOT) depender de ningún SDK de proveedor
de LLM ni de Jackson 2. Solo el adaptador de Claude (`com.docintel.extraction.adapter.claude..`) puede depender de
`com.anthropic..`, `com.fasterxml.jackson.core..` y `com.fasterxml.jackson.databind..`.

#### Scenario: Ninguna clase depende de un SDK de LLM
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con una regla de arquitectura
- **ENTONCES** (THEN) ninguna clase fuera de `com.docintel.extraction.adapter.claude..` depende de paquetes `com.anthropic..`

#### Scenario: Jackson 2 solo en el adaptador
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con una regla de arquitectura
- **ENTONCES** (THEN) ninguna clase fuera de `com.docintel.extraction.adapter.claude..` depende de `com.fasterxml.jackson.core..` ni de `com.fasterxml.jackson.databind..`

#### Scenario: Los tests no llaman a un LLM real
- **DADO** (GIVEN) las dependencias de Maven ya descargadas en el repositorio local y la variable `ANTHROPIC_API_KEY` sin definir
- **CUANDO** (WHEN) se ejecuta `./mvnw -o verify` desde `backend/`
- **ENTONCES** (THEN) el build termina en verde y todos los tests pasan usando solo el extractor falso o el servidor HTTP falso local del adaptador de Claude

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

### Requirement: Fallo del extractor
Si un extractor no puede producir el resultado, DEBE (MUST) lanzar `ExtractionFailedException` con un motivo no nulo
de `ExtractionFailureReason`, un mensaje no nulo ni en blanco y, si el proveedor devolvió un mensaje interpretable con
su uso de tokens (`usage`), sus metadatos; si no, metadatos vacíos. NO DEBE lanzar excepciones propias de un
proveedor. `ExtractionService` DEBE propagar la excepción sin cambiarla.

#### Scenario: Catálogo de motivos
- **DADO** (GIVEN) el catálogo `ExtractionFailureReason`
- **CUANDO** (WHEN) se enumeran sus valores
- **ENTONCES** (THEN) son exactamente, en este orden, `NOT_CONFIGURED`, `AUTHENTICATION_FAILED`, `REQUEST_REJECTED`, `RATE_LIMITED`, `PROVIDER_UNAVAILABLE`, `TIMEOUT`, `TRUNCATED`, `REFUSED`, `EMPTY_RESPONSE` e `INVALID_RESPONSE`
- **Y** `retryable()` es `true` solo para `RATE_LIMITED`, `PROVIDER_UNAVAILABLE` y `TIMEOUT`

#### Scenario: Motivo nulo o mensaje en blanco rechazados
- **DADO** (GIVEN) por separado un motivo `null` con el mensaje `"fallo"`, y el motivo `TIMEOUT` con el mensaje `"  "`
- **CUANDO** (WHEN) se intenta construir la excepción con cada par
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en ambos casos

#### Scenario: Metadatos opcionales del fallo
- **DADO** (GIVEN) los metadatos proveedor `"anthropic"`, modelo `"modelo-de-prueba"`, versión de prompt `"invoice/v1"`, tokens `1200` y `16000`, latencia `9000` ms y coste `0.3248`
- **CUANDO** (WHEN) se construye una excepción `TRUNCATED` con esos metadatos y otra `RATE_LIMITED` con metadatos `null`
- **ENTONCES** (THEN) la primera devuelve exactamente esos metadatos y la segunda devuelve metadatos vacíos

#### Scenario: Fallo propagado por el servicio
- **DADO** (GIVEN) un extractor falso configurado para lanzar `ExtractionFailedException` con motivo `TIMEOUT` y mensaje `"tiempo agotado"`
- **CUANDO** (WHEN) `ExtractionService` procesa una clasificación con candidatos `[INVOICE]` y el texto `{1: "FACTURA Nº F-2026/001"}`
- **ENTONCES** (THEN) el servicio lanza esa misma instancia de la excepción
- **Y** el extractor falso se ha invocado exactamente una vez

#### Scenario: Documento no soportado sin invocar al extractor que falla
- **DADO** (GIVEN) el mismo extractor falso configurado para fallar
- **CUANDO** (WHEN) `ExtractionService` procesa una clasificación con candidatos `[UNSUPPORTED]`
- **ENTONCES** (THEN) no se lanza ninguna excepción, la decisión es `Unsupported` y el extractor falso no se ha invocado

### Requirement: Fábrica de extractores por modelo
La API pública de `extraction` DEBE (MUST) ofrecer la interfaz `DocumentExtractorFactory`, que extiende `AutoCloseable`, con
`forModel(String model)` (un `DocumentExtractor` con la configuración del extractor por defecto salvo el modelo),
`settings()` (un `ExtractorSettings`) y `price(String model)` (un `Optional<TokenPrice>`). Ni la interfaz ni sus records
DEBEN depender de un SDK de LLM ni de `com.docintel.extraction.adapter..`.

#### Scenario: La fábrica no depende del proveedor
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) `DocumentExtractorFactory`, `ExtractorSettings` y `TokenPrice` están en el paquete `com.docintel.extraction` y no dependen de `com.anthropic..` ni de `com.docintel.extraction.adapter..`

### Requirement: Ajustes y precios de la fábrica
`ExtractorSettings` DEBE (MUST) ser un record con `provider`, `configured`, `effort`, `maxTokens`, `maxRetries`, `timeout`,
`invoicePromptVersion`, `deliveryNotePromptVersion` y `promptsSha256`: textos no en blanco, `maxTokens` mayor que 0,
`maxRetries` no negativo, `timeout` positivo y `promptsSha256` de 64 cifras hexadecimales en minúsculas. `TokenPrice` DEBE
ser un record con `inputPerMtok` y `outputPerMtok` (USD por millón de tokens, `BigDecimal`), obligatorios y no negativos.

#### Scenario: Componentes de los records
- **DADO** (GIVEN) los records `ExtractorSettings` y `TokenPrice` del paquete `com.docintel.extraction`
- **CUANDO** (WHEN) se consultan sus componentes
- **ENTONCES** (THEN) los de `ExtractorSettings` son exactamente `provider`, `configured`, `effort`, `maxTokens`, `maxRetries`, `timeout`, `invoicePromptVersion`, `deliveryNotePromptVersion` y `promptsSha256`, en ese orden
- **Y** los de `TokenPrice` son exactamente `inputPerMtok` y `outputPerMtok`

#### Scenario: Precio negativo o ausente rechazado
- **DADO** (GIVEN) por separado `TokenPrice(-0.01, 10)`, `TokenPrice(2, null)` y `TokenPrice(null, 10)`
- **CUANDO** (WHEN) se intenta construir cada uno
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en los tres casos

#### Scenario: Precio cero admitido
- **DADO** (GIVEN) `TokenPrice(0, 0)`
- **CUANDO** (WHEN) se construye
- **ENTONCES** (THEN) no falla y sus dos precios son numéricamente `0`

#### Scenario: Ajustes no válidos rechazados
- **DADO** (GIVEN) por separado un `ExtractorSettings` con `provider` `"  "`, con `effort` `null`, con `maxTokens` `0`, con `maxRetries` `-1`, con `timeout` `0s`, con `invoicePromptVersion` `""` y con `promptsSha256` `"abc"`, y el resto de valores `"anthropic"`, `true`, `"low"`, `16000`, `0`, `600s`, `"v1"`, `"v1"` y 64 ceros
- **CUANDO** (WHEN) se intenta construir cada uno
- **ENTONCES** (THEN) la construcción falla con un error de argumento inválido en los siete casos
