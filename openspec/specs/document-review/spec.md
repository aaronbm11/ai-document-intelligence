# document-review Specification

## Purpose

Define la revisión humana de un documento guardado: sus estados, la corrección de campos, la aprobación, el rechazo, el
control de versiones y el historial, sin modificar lo que extrajo el LLM y sin volver a llamarlo. En sus escenarios:

- **«El servicio de revisión»** es `ReviewService` sin Spring, con un repositorio en memoria y un reloj fijo en
  `2026-12-09T09:30:00.123456789Z`.
- **«La factura completa»** es la fixture `invoice-f-2026-001` normalizada y validada con su texto de página (`VALID`).
- **«La factura dudosa»** es la factura completa, pero con `total` `{ value: "180,00", page: 1, quote: "TOTAL 181,50" }`.
  Su único hallazgo es `TOTAL_INCOHERENTE` y su revisión empieza en `PENDING`.
- **«El albarán»** es la fixture `delivery-note-alb-0457`, normalizada y validada con su texto de página (`VALID`).
- **Datos originales** son los que extrajo el LLM y **datos actuales**, los que resultan de aplicar las correcciones.
- **Espacios exteriores** son los que `Character.isWhitespace` reconoce en los extremos de un texto (también tabuladores y
  saltos de línea), más U+00A0 y U+202F.
- Si no se dice otra cosa, cada acción la hace `"Ana López"` con la versión actual del documento.

## Requirements

### Requirement: Estado inicial de la revisión
Cada documento guardado DEBE (MUST) tener un estado de revisión, independiente de su estado de procesado, y una versión
que empieza en 0. El estado inicial DEBE ser `PENDING` si el estado de procesado es `NEEDS_REVIEW` y `NOT_REQUIRED` si es
`VALID` o `UNSUPPORTED`. Un documento está pendiente si, y solo si, su estado de revisión es `PENDING`.

#### Scenario: Estado inicial de cada resultado
- **DADO** (GIVEN) la API de prueba de `document-api`
- **CUANDO** (WHEN) se suben, por separado:
  - la factura completa;
  - la factura dudosa;
  - un contrato clasificado como `[UNSUPPORTED]`;
  - un `"ALBARÁN-FACTURA Nº 77"` clasificado como `[INVOICE, DELIVERY_NOTE]`;
  - un PDF de 2 páginas en blanco
- **ENTONCES** (THEN) `review.status` es, respectivamente, `"NOT_REQUIRED"`, `"PENDING"`, `"NOT_REQUIRED"`, `"PENDING"`
  y `"PENDING"`
- **Y** en todos `review.version` es `0` y `review.history` es `[]`

### Requirement: Estado tras una corrección
Una corrección NO DEBE (MUST NOT) aprobar ni rechazar el documento, ni cambiar su estado de procesado. Un documento
`PENDING` DEBE seguir `PENDING` aunque ya no tenga errores. Uno `NOT_REQUIRED` DEBE pasar a `PENDING` si los datos
actuales quedan con algún hallazgo `ERROR`, y seguir `NOT_REQUIRED` si no.

#### Scenario: La corrección elimina todos los errores
- **DADO** (GIVEN) el servicio de revisión con la factura dudosa
- **CUANDO** (WHEN) se corrige `total` a `"181.50"`
- **ENTONCES** (THEN) la validación actual es `VALID`, sin hallazgos
- **Y** el estado de revisión sigue siendo `PENDING` y la versión es `1`

#### Scenario: La corrección introduce un error en una factura válida
- **DADO** (GIVEN) el servicio de revisión con la factura completa, en `NOT_REQUIRED`
- **CUANDO** (WHEN) se corrige `total` a `"180.00"` y, en otra acción, a `"181.50"`
- **ENTONCES** (THEN) tras la primera, el único hallazgo actual es `TOTAL_INCOHERENTE` y el estado es `PENDING`
- **Y** tras la segunda no hay hallazgos y el estado sigue siendo `PENDING`

#### Scenario: Corrección sin errores en una factura válida
- **DADO** (GIVEN) el servicio de revisión con la factura completa, en `NOT_REQUIRED`
- **CUANDO** (WHEN) se corrige `currency` a `"EUR"`
- **ENTONCES** (THEN) el estado de revisión sigue siendo `NOT_REQUIRED` y la versión es `1`

### Requirement: Acciones permitidas
Un documento `NOT_REQUIRED` o `PENDING` con extracción DEBE (MUST) poder corregirse, aprobarse y rechazarse; sin
extracción (`NO_TEXT`, `AMBIGUOUS` o `UNSUPPORTED`), solo rechazarse, y lo demás DEBE dar `WithoutExtraction`. `APPROVED`
y `REJECTED` son finales: cualquier acción DEBE dar `Closed`. Una acción no permitida NO DEBE cambiar nada.

#### Scenario: Documento cerrado
- **DADO** (GIVEN) el servicio de revisión con una factura completa aprobada y otra rechazada, las dos en la versión `1`
- **CUANDO** (WHEN) se intenta corregir, aprobar y rechazar cada una con la versión `1`
- **ENTONCES** (THEN) los seis resultados son `Closed`
- **Y** las dos siguen en la versión `1`, con su estado y una sola acción en el historial

#### Scenario: Documento sin extracción
- **DADO** (GIVEN) el servicio de revisión con un documento sin extracción en `PENDING` (`NO_TEXT`) y otro en
  `NOT_REQUIRED` (`UNSUPPORTED`)
- **CUANDO** (WHEN) se intenta corregir y aprobar cada uno, y después se rechaza con el motivo `"No es una factura"`
- **ENTONCES** (THEN) las correcciones y las aprobaciones dan `WithoutExtraction`
- **Y** los dos rechazos se aplican y los documentos quedan `REJECTED`, en la versión `1`

#### Scenario: Documento inexistente
- **DADO** (GIVEN) el servicio de revisión sin documentos
- **CUANDO** (WHEN) se aprueba el id `3f2b8c1e-0000-4000-8000-000000000000`
- **ENTONCES** (THEN) el resultado es `NotFound`

### Requirement: Datos originales y datos actuales
Corregir NO DEBE (MUST NOT) modificar la extracción ni la validación originales, ni llamar al LLM. Los datos actuales
DEBEN ser el resultado de aplicar todas las correcciones, en orden, sobre los originales, y la validación actual DEBE
volver a calcularse con ellos y con el texto de las páginas. Sin correcciones, los datos y la validación actuales DEBEN
ser los originales.

#### Scenario: Original intacto tras dos correcciones
- **DADO** (GIVEN) el servicio de revisión con la factura dudosa
- **CUANDO** (WHEN) se corrige `total` a `"190.00"` y, en otra acción, a `"181.50"`
- **ENTONCES** (THEN) el `total` original sigue siendo `{ value: 180.00, page: 1, quote: "TOTAL 181,50" }` y la validación
  original sigue teniendo `TOTAL_INCOHERENTE`
- **Y** el `total` actual es `{ value: 181.50, page: null, quote: null }` y el resto de campos actuales son iguales a los
  originales

### Requirement: Corrección de un campo
`SET` DEBE (MUST) cambiar el valor de cualquier campo hoja de la factura o del albarán, indicado por su ruta, o dejarlo
ausente con `null`. El valor DEBE llegar como cadena y guardarse sin espacios exteriores. El campo DEBE quedar con `page` y `quote` a `null` y su ruta en `correctedPaths`, que sigue el orden
de los campos.

#### Scenario: Fecha, moneda y texto
- **DADO** (GIVEN) el servicio de revisión con la factura completa
- **CUANDO** (WHEN) se corrigen en una acción `paymentMethod` a `"  Transferencia  "`, `currency` a `"EUR"` y `dueDate` a
  `"2026-12-27"`
- **ENTONCES** (THEN) los valores actuales son `"Transferencia"`, `"EUR"` y la fecha `2026-12-27`, los tres con `page` y
  `quote` a `null`
- **Y** `correctedPaths` es `[dueDate, currency, paymentMethod]` y la validación actual no tiene hallazgos

#### Scenario: Campos del albarán
- **DADO** (GIVEN) el servicio de revisión con el albarán
- **CUANDO** (WHEN) se corrigen en una acción `packageCount` a `"4"`, `totalWeight` a `"13.250"` y
  `receiptSignaturePresent` a `null`
- **ENTONCES** (THEN) `packageCount` es el entero `4`, `totalWeight` es `new BigDecimal("13.250")`, con escala 3, y
  `receiptSignaturePresent` es un campo ausente

#### Scenario: Todas las hojas se pueden corregir
- **DADO** (GIVEN) el servicio de revisión con la factura completa y con el albarán
- **CUANDO** (WHEN) se corrige a `null`, en acciones separadas, cada ruta hoja de los dos
- **ENTONCES** (THEN) todas las correcciones se aplican y el campo de cada ruta queda ausente

### Requirement: Cambios no válidos
Una ruta que no existe en los datos actuales DEBE (MUST) dar `UNKNOWN_PATH` en `changes[i].path`, y un valor que no
cumple el formato de su campo, un error en `changes[i].value`. Una acción DEBE llevar de 1 a 100 cambios y aplicarlos
todos o ninguno. Con algún error, el resultado DEBE ser `Invalid` con todos los errores, y nada DEBE cambiar.

#### Scenario: Un cambio válido y otro no
- **DADO** (GIVEN) el servicio de revisión con la factura dudosa
- **CUANDO** (WHEN) se corrigen en una acción `total` a `"181.50"` e `issueDate` a `"27/11/2026"`
- **ENTONCES** (THEN) el resultado es `Invalid` con un único error: `INVALID_FORMAT` en `changes[1].value`
- **Y** el `total` actual sigue siendo `180.00`, la versión es `0` y el historial está vacío

#### Scenario: Rutas que no existen
- **DADO** (GIVEN) el servicio de revisión con la factura completa, que tiene 2 líneas
- **CUANDO** (WHEN) se intenta, por separado:
  - `SET` en `""`, `totals`, `issuer`, `lines[0]`, `lines[2].amount`, `lines[-1].amount`, `lines[99999999999].amount`,
    `metadata` y `formatIssues`;
  - `ADD` en `issuer` y en `lines[0]`;
  - `REMOVE` en `lines`, `lines[2]` y `total`
- **ENTONCES** (THEN) todos los resultados son `Invalid` con `UNKNOWN_PATH` en `changes[0].path`

#### Scenario: Número de cambios
- **DADO** (GIVEN) el servicio de revisión con la factura completa
- **CUANDO** (WHEN) se envía, por separado, una corrección con 0 cambios, otra con 101 y otra con 100, todos `SET` de
  `currency` a `"EUR"`
- **ENTONCES** (THEN) la primera da `REQUIRED` en `changes`, la segunda `TOO_MANY` en `changes` y la tercera se aplica

### Requirement: Formato de los valores corregidos
Un valor corregido DEBE (MUST) cumplir, sin sus espacios exteriores, el formato de su campo:

- números decimales: `-?(0|[1-9][0-9]{0,14})(\.[0-9]{1,6})?`;
- fechas: `YYYY-MM-DD`, y existir;
- `packageCount`: `0|[1-9][0-9]{0,8}`;
- `receiptSignaturePresent`: `true`;
- `currency`: un código ISO 4217 en mayúsculas;
- `taxId`: `[A-Z0-9]{1,20}`;
- texto: de 1 a 500 caracteres, sin las categorías Unicode `Cc`, `Cf`, `Cs`, `Zl` ni `Zp`.

#### Scenario: Valores con formato no válido
- **DADO** (GIVEN) el servicio de revisión con la factura completa y con el albarán
- **CUANDO** (WHEN) se intenta corregir, por separado:
  - `total` a `"180,00"`, `"1.250.000"`, `"1e3"`, `"+5"`, `"0150.00"` y `"1234567890123456"`;
  - `issueDate` a `"27/11/2026"` y `"2026-02-31"`;
  - `currency` a `"eur"` y `"EUX"`, e `issuer.taxId` a `"B-12345674"`;
  - en el albarán, `packageCount` a `"2.5"` y `"-1"`, y `receiptSignaturePresent` a `"false"`
- **ENTONCES** (THEN) todos los resultados son `Invalid` con `INVALID_FORMAT` en `changes[0].value`

#### Scenario: Textos no válidos
- **DADO** (GIVEN) el servicio de revisión con la factura completa
- **CUANDO** (WHEN) se intenta corregir `issuer.name`, por separado, a `"   "`, a `"Talleres\nNorte"`, a `"Talleres\u0000"`
  y a 501 caracteres `"A"`
- **ENTONCES** (THEN) los errores en `changes[0].value` son, respectivamente, `REQUIRED`, `INVALID_CHARACTERS`,
  `INVALID_CHARACTERS` y `TOO_LONG`
- **Y** corregirlo a 500 caracteres `"A"` se aplica, y corregirlo a `"Talleres Norte\n"` guarda `"Talleres Norte"`

### Requirement: Validación de los campos corregidos
Un campo corregido NO DEBE (MUST NOT) producir `SIN_RESPALDO`. `SET` DEBE quitar de los datos actuales la incidencia de
formato de su ruta y las de las rutas que la contienen, también con `null`. El resto de reglas DEBE aplicarse igual a los
campos corregidos, y los campos sin corregir DEBEN seguir necesitando su cita.

#### Scenario: Confirmar un valor sin respaldo
- **DADO** (GIVEN) el servicio de revisión con la factura completa, pero con las citas de `total` y de `number` cambiadas a
  `"NO ESTÁ EN LA PÁGINA"`
- **CUANDO** (WHEN) se corrige `total` a `"181.50"`, el mismo valor que tenía
- **ENTONCES** (THEN) el único hallazgo actual es `SIN_RESPALDO` en `number`
- **Y** el `total` actual es `{ value: 181.50, page: null, quote: null }`

#### Scenario: Corregir una fecha con formato no válido
- **DADO** (GIVEN) el servicio de revisión con la factura completa, pero con `issueDate`
  `{ value: "31/02/2026", page: 1, quote: "Fecha: 27/11/2026" }`
- **CUANDO** (WHEN) se corrige `issueDate` a `"2026-11-27"`
- **ENTONCES** (THEN) no hay hallazgos actuales ni incidencias de formato actuales
- **Y** la extracción original conserva su incidencia en `issueDate`, con el texto `"31/02/2026"`

#### Scenario: Vaciar un campo obligatorio con formato no válido
- **DADO** (GIVEN) la misma factura con `issueDate` `"31/02/2026"`
- **CUANDO** (WHEN) se corrige `issueDate` a `null`
- **ENTONCES** (THEN) el único hallazgo actual es `CAMPO_OBLIGATORIO_AUSENTE` en `issueDate`

#### Scenario: Vaciar un importe de línea
- **DADO** (GIVEN) el servicio de revisión con la factura completa, pero con `lines[0].amount` `"110,00"`, cuyo único
  hallazgo es `SUMA_LINEAS_INCOHERENTE` (`ERROR`)
- **CUANDO** (WHEN) se corrige `lines[0].amount` a `null` y después se aprueba sin motivo
- **ENTONCES** (THEN) tras la corrección, el único hallazgo actual es `REGLA_NO_EVALUABLE` (`WARNING`) en
  `lines[0].amount` y la decisión actual es `VALID`
- **Y** la aprobación se aplica, y el historial conserva el cambio de `"110.00"` a `null`

#### Scenario: NIF corregido con control incorrecto
- **DADO** (GIVEN) el servicio de revisión con la factura completa
- **CUANDO** (WHEN) se corrige `issuer.taxId` a `"B12345678"`
- **ENTONCES** (THEN) la corrección se aplica y el único hallazgo actual es `NIF_INVALIDO` en `issuer.taxId`, con
  argumentos `["B12345678"]`

### Requirement: Añadir y borrar entradas
`ADD` DEBE (MUST) crear una entrada con todos sus campos ausentes al final de `lines` o `taxBreakdown` y quitar la
incidencia de formato de esa lista. `REMOVE` DEBE borrar una entrada con sus incidencias y sus rutas corregidas; las
entradas siguientes bajan un puesto con las suyas. Cada cambio DEBE aplicarse sobre el resultado del anterior.

#### Scenario: Albarán sin líneas
- **DADO** (GIVEN) el servicio de revisión con el albarán, pero con `lines: []`, cuyo único hallazgo es `SIN_LINEAS`
- **CUANDO** (WHEN) se envían en una acción `ADD` `lines`, `SET` `lines[0].description` a `"Tornillos M6"` y `SET`
  `lines[0].quantity` a `"100"`
- **ENTONCES** (THEN) hay 1 línea actual, con esos dos valores y los demás campos ausentes, y no hay hallazgos
- **Y** la extracción original sigue teniendo 0 líneas

#### Scenario: Lista con formato no válido
- **DADO** (GIVEN) el servicio de revisión con el albarán, pero con `lines` como la cadena `"x"` en la salida bruta, lo
  que da los hallazgos `FORMATO_INVALIDO` y `SIN_LINEAS` en `lines`
- **CUANDO** (WHEN) se envían los mismos tres cambios del escenario anterior
- **ENTONCES** (THEN) no hay hallazgos actuales

#### Scenario: Borrar una línea inventada
- **DADO** (GIVEN) el servicio de revisión con la factura completa, pero con 3 líneas:
  - `lines[0]`, la de `"Tornillos M6"`;
  - `lines[1]`, con `description` `"Arandelas"` e `amount` `"10,00"`, las dos con la cita `"Arandelas 10,00"`, que no
    está en la página;
  - `lines[2]`, la de `"Tuercas M6"`, pero con `amount` `"12,5,0"`
- **CUANDO** (WHEN) se envían en una acción `SET` `lines[2].description` a `"Tuercas M6 zincadas"` y `REMOVE` `lines[1]`
- **ENTONCES** (THEN) hay 2 líneas actuales, y `lines[1].description` es `"Tuercas M6 zincadas"`
- **Y** `correctedPaths` es `[lines[1].description]`
- **Y** el único hallazgo actual es `FORMATO_INVALIDO` en `lines[1].amount`, con argumentos `["12,5,0"]`

#### Scenario: La línea siguiente no hereda la corrección
- **DADO** (GIVEN) el servicio de revisión con la factura completa, pero con 3 líneas: la de `"Tornillos M6"`, la inventada
  del escenario anterior y la de `"Tuercas M6"`, con `amount` `{ value: "50,00", page: 1, quote: "NO ESTÁ EN LA PÁGINA" }`
- **CUANDO** (WHEN) se envían en una acción `SET` `lines[1].amount` a `"10.00"` y `REMOVE` `lines[1]`
- **ENTONCES** (THEN) `correctedPaths` es `[]` y el único hallazgo actual es `SIN_RESPALDO` en `lines[1].amount`

#### Scenario: Borrar la última línea y añadir otra
- **DADO** (GIVEN) el servicio de revisión con la factura completa, que tiene 2 líneas
- **CUANDO** (WHEN) se envían en una acción `SET` `lines[1].amount` a `"50.00"`, `REMOVE` `lines[1]` y `ADD` `lines`
- **ENTONCES** (THEN) hay 2 líneas actuales, los cuatro campos de `lines[1]` están ausentes y `correctedPaths` es `[]`
- **Y** el único hallazgo actual es `REGLA_NO_EVALUABLE` en `lines[1].amount`

#### Scenario: Índices de dos cifras
- **DADO** (GIVEN) el servicio de revisión con la factura completa, pero con 12 líneas iguales a la de `"Tornillos M6"`,
  salvo `lines[10].amount`, que es `"12,5,0"`
- **CUANDO** (WHEN) se envían en una acción `SET` de `description` en `lines[11]` a `"C"`, en `lines[10]` a `"B"` y en
  `lines[1]` a `"A"`, `SET` `lines[1].amount` a `"1.00"` y `REMOVE` `lines[1]`
- **ENTONCES** (THEN) `correctedPaths` es `[lines[9].description, lines[10].description]`, con los valores `"B"` y `"C"`
- **Y** la única incidencia de formato actual está en `lines[9].amount`, con el texto `"12,5,0"`

#### Scenario: Entrada de IVA que faltaba
- **DADO** (GIVEN) el servicio de revisión con la factura completa, pero con `taxBreakdown: []`, cuyo único hallazgo es
  `TOTAL_INCOHERENTE`
- **CUANDO** (WHEN) se envían en una acción `ADD` `taxBreakdown` y `SET` de `taxBreakdown[0].base` a `"150.00"`, de
  `taxBreakdown[0].rate` a `"21"` y de `taxBreakdown[0].amount` a `"31.50"`
- **ENTONCES** (THEN) no hay hallazgos actuales

### Requirement: Aprobación
Aprobar DEBE (MUST) dejar el documento `APPROVED` sin cambiar sus datos. Si la validación actual tiene algún hallazgo
`ERROR`, DEBE exigir un motivo, que se guarda; sin él, el resultado DEBE ser `Invalid` con `REQUIRED` en `reason`. Sin
errores, el motivo es opcional.

#### Scenario: Aprobar con errores
- **DADO** (GIVEN) el servicio de revisión con la factura dudosa
- **CUANDO** (WHEN) se aprueba sin motivo, después con el motivo `"   "` y después con
  `"El total del papel está mal sumado"`
- **ENTONCES** (THEN) los dos primeros resultados son `Invalid` con `REQUIRED` en `reason`, y el documento sigue en
  `PENDING` y en la versión `0`
- **Y** el tercero deja el documento `APPROVED` en la versión `1`, con ese motivo en el historial y el hallazgo actual
  `TOTAL_INCOHERENTE`

#### Scenario: Aprobar sin errores
- **DADO** (GIVEN) el servicio de revisión con la factura completa sin tocar y con la factura dudosa con `total` ya
  corregido a `"181.50"`
- **CUANDO** (WHEN) se aprueban las dos sin motivo
- **ENTONCES** (THEN) las dos quedan `APPROVED`, con motivo `null` en el historial

### Requirement: Rechazo
Rechazar DEBE (MUST) dejar el documento `REJECTED` sin cambiar sus datos, y DEBE exigir siempre un motivo, que se guarda.
Sin él, el resultado DEBE ser `Invalid` con `REQUIRED` en `reason`.

#### Scenario: Rechazar una factura válida
- **DADO** (GIVEN) el servicio de revisión con la factura completa
- **CUANDO** (WHEN) se rechaza sin motivo y después con el motivo `"Factura de otra empresa"`
- **ENTONCES** (THEN) el primer resultado es `Invalid` con `REQUIRED` en `reason`
- **Y** el segundo deja el documento `REJECTED` en la versión `1`, con ese motivo en el historial

### Requirement: Nombre y motivo
Cada acción DEBE (MUST) llevar el nombre de quien la hace, de 1 a 80 caracteres. El motivo tiene 500 como máximo y, en
blanco, cuenta como ausente. Los dos DEBEN guardarse sin espacios exteriores y NO DEBEN admitir caracteres de control, de
formato ni saltos de línea. El sistema NO DEBE tratar el nombre como una identidad: nadie lo verifica.

#### Scenario: Límites del nombre y del motivo
- **DADO** (GIVEN) el servicio de revisión con la factura completa
- **CUANDO** (WHEN) se rechaza, por separado, con el motivo `"Duplicada"` y un nombre `null`, `"  "`, de 81 caracteres
  `"A"`, `"Ana\nLópez"` y `"Ana\u202E"`
- **ENTONCES** (THEN) los errores en `reviewer` son, respectivamente, `REQUIRED`, `REQUIRED`, `TOO_LONG`,
  `INVALID_CHARACTERS` e `INVALID_CHARACTERS`
- **Y** con un nombre vacío y un motivo de 501 caracteres, los errores son `REQUIRED` en `reviewer` y `TOO_LONG` en
  `reason`

#### Scenario: Nombre libre sin espacios exteriores
- **DADO** (GIVEN) el servicio de revisión con la factura completa
- **CUANDO** (WHEN) se corrige `currency` a `"EUR"` con el nombre `"  Ana López  "` y después se aprueba con el nombre
  `"Cualquiera"`
- **ENTONCES** (THEN) las dos acciones se aplican y los nombres del historial son `"Ana López"` y `"Cualquiera"`

### Requirement: Control de versiones
Cada acción aplicada DEBE (MUST) aumentar la versión en 1. Una acción enviada con una versión distinta de la actual, o
que pierde una carrera al guardarse, DEBE dar `VersionConflict` y NO DEBE cambiar nada.

#### Scenario: Dos personas con la misma versión
- **DADO** (GIVEN) el servicio de revisión con la factura dudosa, en la versión `0`
- **CUANDO** (WHEN) `"Ana López"` corrige `total` a `"181.50"` con la versión `0`, y `"Luis Gil"` corrige `total` a
  `"200.00"` con la versión `0` y después con la versión `5`
- **ENTONCES** (THEN) la acción de Ana se aplica y las dos de Luis dan `VersionConflict`
- **Y** el `total` actual es `181.50`, la versión es `1` y el historial tiene una acción

#### Scenario: Carrera al guardar
- **DADO** (GIVEN) el servicio de revisión con la factura completa y un repositorio cuyo `append` lanza
  `ReviewVersionConflictException`
- **CUANDO** (WHEN) se aprueba con la versión actual
- **ENTONCES** (THEN) el resultado es `VersionConflict`

### Requirement: Historial
Cada acción DEBE (MUST) quedar en el historial, en orden, con la versión resultante, el tipo, el nombre, el motivo, la
hora del reloj truncada a microsegundos y sus cambios. Cada cambio DEBE llevar la operación, la ruta y los valores
anterior y nuevo en formato canónico; un `REMOVE`, el contenido de la entrada borrada. El historial NO DEBE modificarse.

#### Scenario: Corrección y aprobación
- **DADO** (GIVEN) el servicio de revisión con la factura dudosa
- **CUANDO** (WHEN) `"Ana López"` envía en una acción `SET` `total` a `"181.50"`, `ADD` `lines` y `REMOVE` `lines[1]`, y
  después `"Luis Gil"` aprueba con el motivo `"Revisada con el papel"`
- **ENTONCES** (THEN) la primera acción del historial tiene versión `1`, tipo `CORRECTION`, nombre `"Ana López"`, motivo
  `null`, fecha `2026-12-09T09:30:00.123456Z` y estos cambios, en orden:
  - `SET` `total`, de `"180.00"` a `"181.50"`;
  - `ADD` `lines`, sin valor anterior ni nuevo;
  - `REMOVE` `lines[1]`, con la entrada borrada `{description: "Tuercas M6", quantity: "50", unitPrice: "1.00", amount:
    "50.00"}`
- **Y** la segunda tiene versión `2`, tipo `APPROVAL`, nombre `"Luis Gil"`, motivo `"Revisada con el papel"` y ningún
  cambio

### Requirement: Registro de la revisión sin datos
Cada acción aplicada DEBE (MUST) registrar, en español, la línea `Revisión registrada: id=<id>, acción=<tipo>`. El log
NO DEBE contener el nombre, el motivo ni los valores, tampoco si la acción falla.

#### Scenario: Log de una revisión
- **DADO** (GIVEN) el servicio de revisión con la factura dudosa, con el id `11111111-1111-1111-1111-111111111111`, y la
  captura de la salida estándar y de errores
- **CUANDO** (WHEN) `"Ana Secreta"` corrige `total` a `"98765.43"`, intenta corregir `total` a `"98765,43"` y rechaza con
  el motivo `"Motivo secreto"`
- **ENTONCES** (THEN) la salida capturada contiene
  `"Revisión registrada: id=11111111-1111-1111-1111-111111111111, acción=CORRECTION"` y la misma línea con
  `acción=REJECTION`
- **Y** no contiene `"Ana Secreta"`, `"98765"` ni `"Motivo secreto"`

### Requirement: Independencia del módulo review
`com.docintel.review..` NO DEBE (MUST NOT) depender de Spring, `jakarta`, Jackson, `com.anthropic`,
`com.docintel.processing..` ni `com.docintel.document..`. Solo `com.docintel.document..` puede depender de
`com.docintel.review..`.

#### Scenario: Reglas de arquitectura de review
- **DADO** (GIVEN) las clases de producción del backend
- **CUANDO** (WHEN) se analizan sus dependencias con reglas de arquitectura
- **ENTONCES** (THEN) ninguna clase de `com.docintel.review..` depende de `org.springframework..`, `jakarta..`,
  `tools.jackson..`, `com.fasterxml.jackson..`, `com.anthropic..`, `com.docintel.processing..` ni
  `com.docintel.document..`
- **Y** ninguna clase de `processing`, `extraction`, `validation` ni `evaluation` depende de `com.docintel.review..`
