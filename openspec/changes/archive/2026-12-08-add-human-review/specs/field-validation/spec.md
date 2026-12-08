## MODIFIED Requirements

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
