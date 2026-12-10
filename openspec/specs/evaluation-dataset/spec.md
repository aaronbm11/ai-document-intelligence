# evaluation-dataset Specification

## Purpose

Define el dataset sintético y etiquetado con el que se evalúa la extracción: dónde vive y cómo se describe, el formato de
las etiquetas, el generador determinista que crea cada PDF y su etiqueta a partir de los mismos datos, su composición y las
comprobaciones que garantizan que la verdad de referencia coincide con los PDF y con la validación. En sus escenarios, «el
dataset» es `evaluation/dataset/v1/` del repositorio y «el generador» es `DatasetGenerator` de los tests del backend con la
semilla `20261209`.

## Requirements

### Requirement: Ubicación y manifiesto del dataset
El dataset DEBE (MUST) estar en `evaluation/dataset/v1/`, con `<id>.pdf` y `<id>.json` por documento y un `manifest.json`
con `version` `"v1"`, `seed` `20261209` y, en orden, `id`, `pdf`, `label`, `sha256` (del PDF, en hexadecimal en minúsculas) y
`pilot` de cada documento. `DatasetReader` (`com.docintel.evaluation`) DEBE cargarlo y fallar con un error de estado ilegal
que nombre el id si falta un fichero o un SHA-256 no coincide.

#### Scenario: Manifiesto del dataset v1
- **DADO** (GIVEN) el dataset
- **CUANDO** (WHEN) se carga con `DatasetReader`
- **ENTONCES** (THEN) tiene 26 documentos, el primero `inv-01` y el último `uns-03`, y versión `"v1"`
- **Y** todos los SHA-256 coinciden con sus PDF

#### Scenario: PDF modificado
- **DADO** (GIVEN) una copia del dataset en una carpeta temporal en la que se ha cambiado el último byte de `inv-03.pdf`
- **CUANDO** (WHEN) se carga con `DatasetReader`
- **ENTONCES** (THEN) falla con un error de estado ilegal cuyo mensaje contiene `"inv-03"`

#### Scenario: Etiqueta que falta
- **DADO** (GIVEN) una copia del dataset en una carpeta temporal sin `dn-02.json`
- **CUANDO** (WHEN) se carga con `DatasetReader`
- **ENTONCES** (THEN) falla con un error de estado ilegal cuyo mensaje contiene `"dn-02"`

### Requirement: Contenido de la etiqueta
Cada etiqueta DEBE (MUST) tener `id`, `expectedType`, `pageCount`, `scanned`, `layout`, `tags`, `expectedDecision` (`VALID`,
`NEEDS_REVIEW` o `UNSUPPORTED`), `expectedFindings` (lista de `{code, path}`) y `extraction`, con la forma del resultado
normalizado del tipo (cada campo `{value, page, quote}`), que se carga como `InvoiceExtraction` o `DeliveryNoteExtraction`
sin incidencias de formato ni metadatos. Una clave desconocida DEBE rechazarse con un error de argumento inválido.

#### Scenario: Etiqueta de factura cargada
- **DADO** (GIVEN) la etiqueta `inv-01.json` del dataset
- **CUANDO** (WHEN) se carga
- **ENTONCES** (THEN) `expectedType` es `INVOICE`, `expectedDecision` es `VALID`, no hay hallazgos esperados y `extraction` es un `InvoiceExtraction` con 2 líneas, `taxBreakdown` de 1 entrada con `rate` numéricamente `21` y retención ausente

#### Scenario: Etiqueta de error sembrado
- **DADO** (GIVEN) la etiqueta `inv-12.json` del dataset
- **CUANDO** (WHEN) se carga
- **ENTONCES** (THEN) `expectedDecision` es `NEEDS_REVIEW` y los hallazgos esperados son exactamente `[{NIF_INVALIDO, issuer.taxId}]`

#### Scenario: Clave desconocida
- **DADO** (GIVEN) una etiqueta válida con la clave adicional `"notes"`
- **CUANDO** (WHEN) se carga
- **ENTONCES** (THEN) falla con un error de argumento inválido

### Requirement: Valores de la etiqueta
En cada `value` de la etiqueta, los importes, cantidades, tipos y pesos DEBEN (MUST) ser cadenas decimales (`"181.50"`), las
fechas cadenas ISO, `packageCount` un entero y `receiptSignaturePresent` `true` o `null`. Una dirección impresa en dos líneas
DEBE tener como `value` las dos líneas unidas con `", "` y como `quote` unidas con un espacio. Un valor con otro tipo JSON DEBE
rechazarse con un error de argumento inválido.

#### Scenario: Dirección en dos líneas
- **DADO** (GIVEN) la etiqueta `inv-01.json`, cuyo emisor tiene la dirección impresa en dos líneas
- **CUANDO** (WHEN) se carga
- **ENTONCES** (THEN) `issuer.address.value` contiene exactamente una `", "` entre las dos líneas y `issuer.address.quote` es igual a ese valor con la `", "` cambiada por `" "`

#### Scenario: Importe como número JSON
- **DADO** (GIVEN) una etiqueta de factura válida salvo que `total.value` es el número JSON `181.5`
- **CUANDO** (WHEN) se carga
- **ENTONCES** (THEN) falla con un error de argumento inválido

### Requirement: Coherencia interna de la etiqueta
La carga DEBE (MUST) fallar con un error de argumento inválido que nombre el id si una etiqueta `UNSUPPORTED` no tiene
`extraction` `null`, `expectedDecision` `UNSUPPORTED` y ningún hallazgo esperado; si una `INVOICE` o `DELIVERY_NOTE` no tiene
`extraction` de su tipo; si una `VALID` tiene hallazgos esperados; o si una `NEEDS_REVIEW` no tiene ninguno.

#### Scenario: No soportado con extracción
- **DADO** (GIVEN) una etiqueta con `id` `"uns-x"`, `expectedType` `UNSUPPORTED` y una `extraction` de factura
- **CUANDO** (WHEN) se carga
- **ENTONCES** (THEN) falla con un error de argumento inválido cuyo mensaje contiene `"uns-x"`

#### Scenario: Decisión incoherente con los hallazgos
- **DADO** (GIVEN) por separado una etiqueta de factura con `expectedDecision` `VALID` y un hallazgo esperado, y otra con `NEEDS_REVIEW` sin hallazgos esperados
- **CUANDO** (WHEN) se carga cada una
- **ENTONCES** (THEN) las dos fallan con un error de argumento inválido

### Requirement: Generador determinista
El generador DEBE (MUST) estar en `backend/src/test/java/com/docintel/evaluation/dataset/`, en Java con PDFBox, y crear cada
PDF y su etiqueta desde una única descripción en memoria del documento, con la semilla fija. Dos generaciones DEBEN dar bytes
idénticos. Los PDF DEBEN tener `CreationDate` y `ModDate` `2026-12-09T00:00:00Z`, `Producer` `docintel-dataset-generator/1` y
un `/ID` derivado de la semilla y del id.

#### Scenario: Dos generaciones idénticas
- **DADO** (GIVEN) el generador
- **CUANDO** (WHEN) se genera el dataset dos veces en dos carpetas temporales distintas
- **ENTONCES** (THEN) las dos carpetas tienen los mismos ficheros con los mismos bytes

#### Scenario: Metadatos fijos del PDF
- **DADO** (GIVEN) el PDF `inv-01.pdf` generado
- **CUANDO** (WHEN) se leen sus metadatos
- **ENTONCES** (THEN) `CreationDate` y `ModDate` son `2026-12-09T00:00:00Z` y `Producer` es `"docintel-dataset-generator/1"`

#### Scenario: Dataset del repositorio al día
- **DADO** (GIVEN) el dataset y el generador
- **CUANDO** (WHEN) se genera el dataset en una carpeta temporal y se compara con el del repositorio
- **ENTONCES** (THEN) `manifest.json` es igual quitando los `sha256` de los dos, y todas las etiquetas son iguales
- **Y** el texto por página de cada PDF no escaneado, leído con `PdfTextExtractor`, es igual en los dos
- **Y** no se comparan los bytes ni el SHA-256 de ningún PDF, porque pueden cambiar con la versión de Java o de zlib

### Requirement: Escritura del dataset
El dataset DEBE (MUST) escribirse en `evaluation/dataset/v1/` solo con `./mvnw -Pdataset -Dgroups=dataset test`, mediante un
test con la etiqueta JUnit `dataset`, que DEBE estar excluida del build por defecto y de los perfiles `ocr` y `llm`.

#### Scenario: El build por defecto no escribe el dataset
- **DADO** (GIVEN) las dependencias de Maven ya descargadas
- **CUANDO** (WHEN) se ejecuta `./mvnw -o verify` desde `backend/`
- **ENTONCES** (THEN) en `target/surefire-reports` no aparece el test con la etiqueta `dataset` y `evaluation/dataset/v1/` no cambia

### Requirement: Composición del dataset v1
El dataset DEBE (MUST) tener exactamente los 26 documentos de la tabla de la decisión 2 de `design.md`: 15 `INVOICE`
(`inv-01` a `inv-15`), 8 `DELIVERY_NOTE` (`dn-01` a `dn-08`) y 3 `UNSUPPORTED` (`uns-01` a `uns-03`); tres maquetaciones
(`A`, `B`, `C`); facturas con uno, dos y tres tipos de IVA y con IRPF; albaranes valorados y sin importes, con y sin firma;
documentos de varias páginas; 4 escaneados y 6 errores sembrados. Los documentos piloto DEBEN ser exactamente `inv-02` y
`dn-01`.

#### Scenario: Recuentos del dataset
- **DADO** (GIVEN) el dataset cargado
- **CUANDO** (WHEN) se cuentan sus documentos
- **ENTONCES** (THEN) hay 15 `INVOICE`, 8 `DELIVERY_NOTE` y 3 `UNSUPPORTED`
- **Y** cada maquetación `A`, `B` y `C` aparece en al menos 7 documentos
- **Y** hay 4 con `scanned` `true`: `inv-10`, `inv-11`, `dn-06` y `uns-03`
- **Y** hay 4 con más de una página: `inv-06` (2), `inv-07` (3), `dn-04` (2) y `uns-02` (2)
- **Y** los piloto son exactamente `inv-02` y `dn-01`

#### Scenario: Variedad de facturas y albaranes
- **DADO** (GIVEN) el dataset cargado
- **CUANDO** (WHEN) se miran las etiquetas
- **ENTONCES** (THEN) hay al menos 3 facturas con 1 entrada en `taxBreakdown`, al menos 3 con 2 o más y al menos 1 con 3
- **Y** hay al menos 2 facturas con `withholding.amount` con valor
- **Y** hay al menos 2 albaranes con importes en las líneas y al menos 2 sin ellos
- **Y** hay al menos 2 albaranes con `receiptSignaturePresent` `true` y al menos 2 con él ausente

#### Scenario: Errores sembrados
- **DADO** (GIVEN) el dataset cargado
- **CUANDO** (WHEN) se listan los documentos con `expectedDecision` `NEEDS_REVIEW`
- **ENTONCES** (THEN) son exactamente `inv-12` (`NIF_INVALIDO` en `issuer.taxId`), `inv-13` (`TOTAL_INCOHERENTE` en `total`), `inv-14` (`VENCIMIENTO_ANTERIOR_A_EMISION` en `dueDate`), `inv-15` (`SUMA_LINEAS_INCOHERENTE` en `taxableBase`), `dn-07` (`CANTIDAD_NO_POSITIVA` en `lines[1].quantity`) y `dn-08` (`SUMA_LINEAS_INCOHERENTE` en `total`)

### Requirement: Solo datos inventados
Los nombres de empresas y personas y las direcciones DEBEN (MUST) salir del catálogo fijo de datos inventados del
generador, y los identificadores fiscales, de números aleatorios con la semilla. El dataset NO DEBE contener datos copiados
de documentos reales.

#### Scenario: Partes del catálogo inventado
- **DADO** (GIVEN) el dataset cargado y el catálogo del generador
- **CUANDO** (WHEN) se recorren `issuer`, `recipient`, `supplier` y `customer` de todas las etiquetas
- **ENTONCES** (THEN) cada `name` y cada `address` con valor está en el catálogo

### Requirement: Verdad de referencia coherente
Para cada documento `INVOICE` o `DELIVERY_NOTE`, validar la `extraction` de su etiqueta con `InvoiceValidator` o
`DeliveryNoteValidator` y el texto por página de su PDF DEBE (MUST) dar exactamente `expectedDecision` y los hallazgos
`expectedFindings` (código y ruta), sin ningún `SIN_RESPALDO`. En los no escaneados, el texto es el que lee
`PdfTextExtractor`; en los escaneados, el texto que el generador dibujó antes de convertir la página en imagen.

#### Scenario: Factura válida coherente
- **DADO** (GIVEN) la etiqueta de `inv-01` y el texto por página de `inv-01.pdf` leído con `PdfTextExtractor`
- **CUANDO** (WHEN) se valida la extracción de la etiqueta
- **ENTONCES** (THEN) la decisión es `VALID` y no hay hallazgos

#### Scenario: Error sembrado detectado
- **DADO** (GIVEN) la etiqueta de `inv-15` y el texto por página de `inv-15.pdf`
- **CUANDO** (WHEN) se valida la extracción de la etiqueta
- **ENTONCES** (THEN) la decisión es `NEEDS_REVIEW` y hay exactamente un hallazgo, `SUMA_LINEAS_INCOHERENTE` en `taxableBase`

#### Scenario: Todos los documentos coherentes
- **DADO** (GIVEN) el dataset cargado
- **CUANDO** (WHEN) se valida la extracción de cada etiqueta `INVOICE` y `DELIVERY_NOTE` con el texto que le corresponde
- **ENTONCES** (THEN) los 23 documentos dan su `expectedDecision` y sus `expectedFindings` exactos, y ninguno tiene `SIN_RESPALDO`

### Requirement: Texto de los PDF del dataset
Los PDF no escaneados DEBEN (MUST) tener texto nativo útil en todas sus páginas. Los escaneados NO DEBEN tener texto nativo
útil en ninguna página, para que pasen por el OCR, y con Tesseract real DEBEN dar texto con origen `OCR` en todas sus páginas.

#### Scenario: Nativos y escaneados sin OCR
- **DADO** (GIVEN) `PdfTextExtractor` con la configuración por defecto y un OCR falso que responde `UNAVAILABLE`
- **CUANDO** (WHEN) se procesa cada PDF del dataset
- **ENTONCES** (THEN) las páginas de los 22 no escaneados tienen origen `NATIVE`
- **Y** cada página de `inv-10`, `inv-11`, `dn-06` y `uns-03` tiene el aviso `OCR_UNAVAILABLE`

#### Scenario: Escaneados legibles por el OCR
- **DADO** (GIVEN) Tesseract instalado con el idioma `spa` y el test con la etiqueta `ocr`
- **CUANDO** (WHEN) se procesan `inv-10.pdf`, `inv-11.pdf`, `dn-06.pdf` y `uns-03.pdf` con `./mvnw -Pocr verify`
- **ENTONCES** (THEN) todas sus páginas tienen origen `OCR`
- **Y** el texto de `inv-10` contiene el número de factura de su etiqueta
