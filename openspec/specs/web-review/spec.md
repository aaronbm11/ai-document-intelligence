# web-review Specification

## Purpose

Define la pantalla de un documento: el PDF junto a los datos, la evidencia de cada campo, las incidencias, la corrección, la
aprobación, el rechazo, el historial y los datos del LLM. Usa las reglas de `document-review` y de `document-api`. «La web de
prueba», «la web real» y las facturas son las de `web-app`. En la web de prueba, el visor del PDF se sustituye por uno falso que
anota la página y la cita que recibe. Si no se dice otra cosa, quien revisa es `"Ana López"`.

## Requirements

### Requirement: PDF junto a los datos
El detalle DEBE (MUST) mostrar el PDF original y los datos actuales del documento, uno al lado del otro desde 1024 px de ancho y
en dos pestañas por debajo. El visor DEBE permitir cambiar de página, ampliar, reducir, ajustar al ancho y abrir el original. Si
el PDF no se puede cargar, los datos DEBEN seguir funcionando.

#### Scenario: Escritorio y teléfono
- **DADO** (GIVEN) la web real con una factura guardada
- **CUANDO** (WHEN) se abre en 1280 × 800 y en 360 × 640
- **ENTONCES** (THEN) en la primera se ven a la vez el número `"F-2026/001"` en los datos y la página 1 dibujada
- **Y** en la segunda se ven los datos y, al elegir la pestaña «PDF», la página

#### Scenario: Recorrer un PDF de 3 páginas
- **DADO** (GIVEN) la web real con un PDF guardado de 3 páginas
- **CUANDO** (WHEN) se pulsa dos veces «Página siguiente»
- **ENTONCES** (THEN) se ve `"3 de 3"`, la capa de texto es la de la página 3 y «Página siguiente» está desactivado

#### Scenario: PDF que no llega
- **DADO** (GIVEN) la web real, donde la petición a `/content` falla con 502
- **CUANDO** (WHEN) se abre una factura
- **ENTONCES** (THEN) el visor muestra `"No se puede mostrar el PDF"` y «Reintentar», y los datos se ven completos

### Requirement: Todos los campos del documento
El detalle DEBE (MUST) mostrar todos los campos del tipo del documento, agrupados y con su nombre en el idioma actual, también los
ausentes. Las líneas y el desglose de IVA DEBEN mostrar cada entrada, numeradas desde 1. Los valores son los de
`review.extraction`.

#### Scenario: Factura y albarán completos
- **DADO** (GIVEN) la web de prueba con la factura completa y con el albarán
- **CUANDO** (WHEN) se abre cada uno
- **ENTONCES** (THEN) hay exactamente un campo por cada ruta hoja de `review.extraction.fields`
- **Y** en la factura se ven `"27 nov 2026"`, `"181,50"` y `"21 %"`, y en el albarán, `"3"` en los bultos, `"12,5"` en el peso y
  `"Sí"` en la firma de recepción

### Requirement: Estado de la evidencia
Cada campo DEBE (MUST) mostrar uno de estos estados, con icono y texto propios: con respaldo, sin respaldo, corregido, vaciado a
mano, ausente o con formato no reconocido. Con respaldo y sin respaldo DEBEN mostrar la página y la cita. Un campo corregido NO
DEBE mostrar página ni cita como si fueran suyas.

#### Scenario: Los estados de un vistazo
- **DADO** (GIVEN) la web de prueba con la factura con incidencias, con `paymentMethod` corregido a `"Transferencia"` y
  `dueDate` vaciado por una persona
- **CUANDO** (WHEN) se abre
- **ENTONCES** (THEN) los estados son:
  - `taxableBase`: `"pág. 1"` y la cita `"Base imponible 150,00"`;
  - `number`: `"Sin respaldo"`, con la cita recibida;
  - `paymentMethod`: `"Corregido a mano"`, sin página;
  - `dueDate`: `"Vaciado a mano"`;
  - `series`: `"No consta"`;
  - `issueDate`: `"Formato no reconocido"` y `"31/02/2026"`
- **Y** cada uno de los seis tiene un icono distinto

### Requirement: Valor sin página o sin cita
Un valor del LLM sin página o sin cita DEBE (MUST) mostrarse sin respaldo, decir que la IA no indicó dónde lo leyó y enseñar el dato que sí
haya. NO DEBE tener un botón para ir a la evidencia.

#### Scenario: Evidencia incompleta
- **DADO** (GIVEN) la web de prueba con la factura completa, con `SIN_RESPALDO` en `total`, `{"value": "181.50", "page": null, "quote":
  "TOTAL 181,50"}`, y en `number`, `{"value": "F-2026/001", "page": 1, "quote": null}`
- **CUANDO** (WHEN) se abre
- **ENTONCES** (THEN) los dos muestran `"Sin respaldo"` y `"La IA no indicó dónde lo leyó."`, el primero con la cita y el segundo con
  `"pág. 1"`
- **Y** ninguno de los dos tiene botón de evidencia

### Requirement: Ir a la evidencia
Al elegir la evidencia de un campo, el visor DEBE (MUST) ir a su página y señalar todas las apariciones de la cita, sin distinguir
mayúsculas ni espacios. En pantallas estrechas DEBE abrir la pestaña del PDF y ofrecer volver al campo.

#### Scenario: Cita señalada sobre el PDF
- **DADO** (GIVEN) la web real con una factura guardada, en Chromium y en Firefox
- **CUANDO** (WHEN) se elige la evidencia de `total`, con la cita `"TOTAL 181,50"`
- **ENTONCES** (THEN) hay un subrayado visible que se solapa con el texto `"TOTAL 181,50"` de la página y no con
  `"Base imponible"`

#### Scenario: Cita repartida en varios trozos
- **DADO** (GIVEN) los textos de una página `["Tornillos  M6", " ", "100", "1,00", "100,00"]` y la cita
  `"TORNILLOS M6 100 1,00"`
- **CUANDO** (WHEN) se busca la cita
- **ENTONCES** (THEN) el resultado abarca del principio del primer texto al final del cuarto, sin el quinto

#### Scenario: Ida y vuelta en el teléfono
- **DADO** (GIVEN) la web real en 360 × 640 con una factura abierta
- **CUANDO** (WHEN) se elige la evidencia de `total` y después «Volver al campo»
- **ENTONCES** (THEN) primero se ve el PDF con la cita señalada, y después los datos, con el foco en la evidencia de `total`

### Requirement: Cita que no se puede señalar
Si la cita no se localiza en la página, el visor DEBE (MUST) ir a la página, decir que no la puede señalar y mostrar la cita. NO
DEBE señalar otro texto. Si la página no existe en el PDF, DEBE quedarse donde está y decirlo.

#### Scenario: Página escaneada
- **DADO** (GIVEN) la web real con una factura en una página escaneada, leída con OCR
- **CUANDO** (WHEN) se elige la evidencia de `number`
- **ENTONCES** (THEN) se ve `"No se puede señalar la cita en esta página."` con la cita, y no hay ningún subrayado

#### Scenario: Página inexistente
- **DADO** (GIVEN) la web real con una factura de 1 página cuyo `number` tiene `page` `9` y el hallazgo `SIN_RESPALDO`
- **CUANDO** (WHEN) se elige su evidencia
- **ENTONCES** (THEN) el visor sigue en `"1 de 1"` y se ve `"El PDF no tiene página 9."`

### Requirement: Incidencias
El detalle DEBE (MUST) mostrar los hallazgos de `review.validation` junto a su campo, su entrada o su grupo, y en un resumen al
principio, con errores y avisos distinguidos por icono y texto. Cada elemento del resumen DEBE llevar el foco a ese sitio; si la ruta no
se reconoce, DEBE verse solo en el resumen. También DEBE mostrar los avisos del procesado del PDF.

#### Scenario: Del resumen al campo
- **DADO** (GIVEN) la web de prueba con la factura dudosa
- **CUANDO** (WHEN) se abre y se elige el único elemento del resumen
- **ENTONCES** (THEN) el resumen dice `"1 incidencia"` y el mensaje es
  `"El total (180,00) no coincide con base + IVA − IRPF (181,50)."`
- **Y** el mismo mensaje está junto a `total`, que recibe el foco

#### Scenario: Hallazgo de una lista y aviso del PDF
- **DADO** (GIVEN) la web de prueba con el albarán sin líneas, con `SIN_LINEAS` en `lines` y el aviso `OCR_FAILED` de la
  página 2
- **CUANDO** (WHEN) se abre
- **ENTONCES** (THEN) el mensaje de `SIN_LINEAS` está en el grupo «Líneas» y se ve `"El OCR falló en la página 2."`

#### Scenario: Hallazgos de un grupo, de una entrada y de una ruta desconocida
- **DADO** (GIVEN) la web de prueba con la factura completa y los hallazgos `FORMATO_INVALIDO` en `issuer`, en `lines[0]` y en `futuro`
- **CUANDO** (WHEN) se abre y se eligen los dos primeros en el resumen
- **ENTONCES** (THEN) sus mensajes están en las cabeceras de «Emisor» y de la línea 1, que reciben el foco
- **Y** el tercero está en el resumen, que dice `"3 incidencias"`, y no es un enlace

### Requirement: Valor original y valor corregido
Un campo corregido DEBE (MUST) mostrar también el valor que extrajo el LLM, con su página y su cita. En las listas, el original DEBE
ser el de la misma entrada aunque otras se hayan borrado. Una entrada añadida a mano DEBE decirlo.

#### Scenario: Línea que ha cambiado de puesto
- **DADO** (GIVEN) la web de prueba con la factura completa, donde una persona ha borrado `lines[0]`, ha añadido una línea y ha
  corregido `lines[0].description`, que era la de `"Tuercas M6"`, a `"Tuercas M6 zincadas"`
- **CUANDO** (WHEN) se abre
- **ENTONCES** (THEN) la línea 1 muestra `"Tuercas M6 zincadas"` y como original `"Tuercas M6"`, no `"Tornillos M6"`
- **Y** la línea 2 muestra `"Añadida a mano"`, sin original

### Requirement: Borrador de correcciones
La persona DEBE (MUST) poder cambiar varios campos antes de guardar. La pantalla DEBE marcar cada campo cambiado, contar los cambios
y permitir deshacer uno o descartarlos todos. Volver a dejar el valor actual DEBE quitar el cambio. Nada DEBE enviarse hasta pulsar
«Guardar».

#### Scenario: Varios cambios y deshacer
- **DADO** (GIVEN) la web de prueba con la factura dudosa
- **CUANDO** (WHEN) se corrige `total` a `181,50`, `currency` a `EUR` y `series` a `A`, y se deshace `series`
- **ENTONCES** (THEN) el contador pasa por 1, 2 y 3 y acaba en `"2 cambios sin guardar"`, y no hay peticiones nuevas
- **Y** al escribir otra vez `180,00` en `total` queda `"1 cambio sin guardar"`

#### Scenario: Confirmar y vaciar
- **DADO** (GIVEN) la web de prueba con la factura con incidencias
- **CUANDO** (WHEN) se pulsa «Confirmar valor» en `number`, que está sin respaldo, y «Dejar vacío» en `issueDate`, y se guarda
- **ENTONCES** (THEN) `changes` es `[{"op": "SET", "path": "number", "value": "F-2026/001"}, {"op": "SET", "path": "issueDate",
  "value": null}]`
- **Y** «Confirmar valor» no aparece en `taxableBase`, que tiene respaldo

### Requirement: Añadir y borrar entradas en el borrador
La persona DEBE (MUST) poder añadir y borrar líneas y entradas de IVA. Las operaciones DEBEN enviarse en este orden: los `SET` sobre
lo que ya existe, los `REMOVE` de mayor a menor índice y, por cada entrada nueva, su `ADD` y sus `SET`. Borrar una entrada nueva
DEBE quitarla del borrador sin enviar nada, y borrar una ya guardada DEBE quitar sus `SET`.

#### Scenario: Corregir, borrar y añadir a la vez
- **DADO** (GIVEN) la web de prueba con la factura completa, que tiene 2 líneas
- **CUANDO** (WHEN) se añade una línea con la descripción `Portes` y el importe `10`, se borra la línea 1, se cambia el importe de
  la línea 2 a `60,00`, se añade otra línea, se borra esta última y se guarda
- **ENTONCES** (THEN) `changes` es, en orden:
  - `{"op": "SET", "path": "lines[1].amount", "value": "60.00"}`;
  - `{"op": "REMOVE", "path": "lines[0]"}`;
  - `{"op": "ADD", "path": "lines"}`;
  - `{"op": "SET", "path": "lines[1].description", "value": "Portes"}`;
  - `{"op": "SET", "path": "lines[1].amount", "value": "10"}`

#### Scenario: Editar una línea y borrarla después
- **DADO** (GIVEN) la web de prueba con la factura completa
- **CUANDO** (WHEN) se cambian la descripción y el importe de la línea 1, se borra la línea 1, se deshace el borrado, se vuelve a borrar y se
  guarda
- **ENTONCES** (THEN) el contador es, sucesivamente, 1, 2, 1, 2 y 1
- **Y** `changes` es `[{"op": "REMOVE", "path": "lines[0]"}]`

#### Scenario: Demasiados cambios
- **DADO** (GIVEN) un borrador de la factura completa con 50 líneas nuevas, cada una con su descripción
- **CUANDO** (WHEN) se añade otra línea
- **ENTONCES** (THEN) con las primeras 50, que son 100 operaciones, se puede guardar
- **Y** con la siguiente no, y se ve `"Como máximo se pueden guardar 100 cambios a la vez."`

### Requirement: Números escritos a mano
La web DEBE (MUST) convertir el número que escribe la persona al formato canónico de la API según la decisión 6 del diseño, sin usar
`number`. DEBE mostrar cómo lo ha entendido. Un texto con dos lecturas posibles DEBE rechazarse con las dos alternativas, no
adivinarse.

#### Scenario: Números en castellano
- **DADO** (GIVEN) el idioma castellano
- **CUANDO** (WHEN) se convierten `181,5`, `1,234`, `1.234,50`, `1.234.567`, `1 234,50`, `1,234.50`, `181.50`, `0.125`, `1234.567`, `0150`,
  `−5`, `-0,00`, `-1.234,5` y `999999999999999,123456`
- **ENTONCES** (THEN) los resultados son `181.5`, `1.234`, `1234.50`, `1234567`, `1234.50`, `1234.50`, `181.50`, `0.125`, `1234.567`, `150`,
  `-5`, `0.00`, `-1234.5` y `999999999999999.123456`

#### Scenario: Números en inglés
- **DADO** (GIVEN) el idioma inglés
- **CUANDO** (WHEN) se convierten `181.5`, `1,234.50`, `1,234,567`, `1 234.50`, `1.234,50`, `1.234` y `181,50`
- **ENTONCES** (THEN) los resultados son `181.5`, `1234.50`, `1234567`, `1234.50`, `1234.50`, `1.234` y `181.50`

#### Scenario: Números rechazados
- **DADO** (GIVEN) el idioma castellano y, por separado, el inglés
- **CUANDO** (WHEN) se convierten, en castellano, `1.234`, `-1.234`, `,5`, `5,`, `1,2,3`, `1e3`, `12 €`, `1234567890123456` y
  `0,1234567`, y en inglés, `1,234`, `.5` y `5.`
- **ENTONCES** (THEN) ninguno se acepta, y los errores de `1.234` y de `1,234` son
  `"Escribe 1234 o 1,234: así no se sabe si el punto separa miles."` y
  `"Write 1234 or 1.234: it is unclear whether the comma separates thousands."`
- **Y** el de `-1.234` propone `-1234` y `-1,234`

#### Scenario: Interpretación a la vista
- **DADO** (GIVEN) la web de prueba con la factura dudosa
- **CUANDO** (WHEN) se escribe en `total` `1234.5` y después `1.234`
- **ENTONCES** (THEN) primero se ve `"Se guardará 1.234,50"`
- **Y** después se ve el error junto al campo, unido a él con `aria-describedby`, y no se puede guardar

### Requirement: Fechas y otros campos escritos a mano
Las fechas DEBEN (MUST) elegirse con un control que entrega `AAAA-MM-DD`. La moneda y el NIF DEBEN pasarse a mayúsculas, y el NIF
perder espacios, puntos y guiones. La firma de recepción solo DEBE admitir «Sí» o «No consta». Los textos DEBEN tener de 1 a 500
caracteres, sin saltos de línea ni caracteres de control.

#### Scenario: Conversión de cada tipo
- **DADO** (GIVEN) la web de prueba con la factura completa, con otro valor en `issuer.taxId`, y con el albarán
- **CUANDO** (WHEN) se pone `issueDate` en el 1 de diciembre de 2026, `currency` en `eur`, `issuer.taxId` en `b-12.345.674`,
  `paymentMethod` en `"  Transferencia "` y, en el albarán, `packageCount` en `4` y la firma en «No consta», y se guardan
- **ENTONCES** (THEN) los valores enviados son `"2026-12-01"`, `"EUR"`, `"B12345674"`, `"Transferencia"`, `"4"` y `null`

#### Scenario: Valores que no se pueden guardar
- **DADO** (GIVEN) la web de prueba con la factura completa y con el albarán
- **CUANDO** (WHEN) se escribe, por separado, `EURO` en `currency`, 501 caracteres en `issuer.name` y `2,5` en `packageCount`
- **ENTONCES** (THEN) cada campo muestra su error y no se puede guardar

### Requirement: Textos extraídos de varios renglones
Al editar o confirmar un texto extraído, la web DEBE (MUST) quitar sus caracteres invisibles (`Cf` y `Cs`) y cambiar por un solo espacio cada
grupo de saltos de línea, tabuladores y otros caracteres de control (`Cc`, `Zl` y `Zp`), con los espacios de alrededor. DEBE mostrar, antes de
guardar, el texto que se enviará. Abrir el control sin tocarlo NO DEBE ser un cambio.

#### Scenario: Corregir una dirección de dos renglones
- **DADO** (GIVEN) la web de prueba con la factura completa, pero con `issuer.address` `"C/ Mayor 1\n28001 Madrid"`
- **CUANDO** (WHEN) se abre su control, se añade ` (España)` al final y se guarda
- **ENTONCES** (THEN) al abrirlo, el control contiene `C/ Mayor 1 28001 Madrid` y no hay cambios sin guardar
- **Y** `changes` es `[{"op": "SET", "path": "issuer.address", "value": "C/ Mayor 1 28001 Madrid (España)"}]`

#### Scenario: Confirmar un valor con caracteres de control
- **DADO** (GIVEN) la web de prueba con la factura completa, pero con `SIN_RESPALDO` en `issuer.address`, cuyo valor es
  `"C/ Mayor 1 \r\n 28001\tMad\u00ADrid"`
- **CUANDO** (WHEN) se pulsa «Confirmar valor» y se guarda
- **ENTONCES** (THEN) antes de guardar se ve `"Se guardará C/ Mayor 1 28001 Madrid"`
- **Y** `changes` es `[{"op": "SET", "path": "issuer.address", "value": "C/ Mayor 1 28001 Madrid"}]`

### Requirement: Firma con formato no reconocido
Si la firma de recepción tiene un formato no reconocido y no se ha editado, su control NO DEBE (MUST NOT) tener ninguna opción marcada. Elegir
«No consta» DEBE ser un cambio que envía `null`.

#### Scenario: Aclarar que la firma no consta
- **DADO** (GIVEN) la web de prueba con el albarán, pero con `receiptSignaturePresent` ausente, una incidencia de formato en esa ruta con
  `rawValue` `"false"` y su hallazgo `FORMATO_INVALIDO`
- **CUANDO** (WHEN) se abre su control, se elige «No consta» y se guarda
- **ENTONCES** (THEN) al abrirlo, ni «Sí» ni «No consta» están marcados y no hay cambios sin guardar
- **Y** `changes` es `[{"op": "SET", "path": "receiptSignaturePresent", "value": null}]`

### Requirement: Dejar un campo vacío
Solo «Dejar vacío» y, en la firma de recepción, «No consta» DEBEN (MUST) enviar `null`. En un campo con valor, un control en blanco o una
fecha incompleta DEBE ser un error junto al campo e impedir guardar. En un campo ausente o de una entrada nueva, en blanco DEBE contar como
sin cambio, y una fecha incompleta DEBE ser un error.

#### Scenario: Borrar el texto no vacía el campo
- **DADO** (GIVEN) la web de prueba con la factura completa
- **CUANDO** (WHEN) se borra el contenido de los controles de `total` y de `issueDate` y se pulsa «Guardar», y después se pulsa «Dejar vacío»
  en los dos y se guarda
- **ENTONCES** (THEN) la primera vez cada campo muestra `"Escribe un valor o pulsa «Dejar vacío»."` y no hay ninguna petición
- **Y** la segunda, `changes` es `[{"op": "SET", "path": "issueDate", "value": null}, {"op": "SET", "path": "total", "value": null}]`

#### Scenario: Campos que ya estaban vacíos
- **DADO** (GIVEN) la web de prueba con la factura completa, donde `series` y `dueDate` están ausentes
- **CUANDO** (WHEN) se escribe `A` en `series` y se borra, se añade una línea sin rellenar, y `dueDate` queda a medias, con `value` `""` y
  `validity.badInput` `true`
- **ENTONCES** (THEN) `series` no tiene cambio ni error, y `dueDate` muestra `"La fecha está incompleta."` e impide guardar
- **Y** al corregir `dueDate` al 27 de diciembre de 2026, `changes` es `SET` `dueDate` `"2026-12-27"` y `ADD` `lines`, sin más `SET`

### Requirement: Guardar las correcciones
Guardar DEBE (MUST) enviar en una sola petición todos los cambios, el nombre y la `version` sobre la que se hicieron. Si se aplica,
la pantalla DEBE mostrar el documento de la respuesta y vaciar el borrador. Mientras se envía, NO DEBE poder enviarse otra vez.
Guardar NO DEBE aprobar el documento.

#### Scenario: Corregir el total
- **DADO** (GIVEN) la web de prueba con la factura dudosa, en la versión `0`
- **CUANDO** (WHEN) se corrige `total` a `181,50`, se escribe el nombre y se pulsa «Guardar» dos veces seguidas
- **ENTONCES** (THEN) hay una única petición, `POST …/review/corrections`, con `{"version": 0, "reviewer": "Ana López", "changes":
  [{"op": "SET", "path": "total", "value": "181.50"}]}`
- **Y** con la respuesta, `total` muestra `"Corregido a mano"`, no hay incidencias ni cambios sin guardar y el estado sigue en
  `"Pendiente"`

#### Scenario: Falta el nombre
- **DADO** (GIVEN) la web de prueba con un cambio en el borrador y el nombre en blanco
- **CUANDO** (WHEN) se pulsa «Guardar»
- **ENTONCES** (THEN) no hay ninguna petición, y el campo del nombre recibe el foco y muestra su error

### Requirement: Errores de validación de la API en su campo
Cada error de un 422 `invalid-review` DEBE (MUST) mostrarse, con el mensaje de la API, junto al campo que lo causó: el dato del
cambio, el nombre o el motivo. El foco DEBE ir al primero y el borrador DEBE conservarse. Un 400 u otro error, o uno sin campo
conocido, DEBE mostrarse junto a los botones, sin perder el borrador.

#### Scenario: Error en el segundo cambio
- **DADO** (GIVEN) la web de prueba con la factura completa y un borrador con `total` `190,00` y `currency` `EUX`
- **CUANDO** (WHEN) se guarda y la API responde 422 con un error `INVALID_FORMAT` en `changes[1].value`
- **ENTONCES** (THEN) el mensaje de la API está junto a `currency`, que recibe el foco, y `total` no tiene error
- **Y** los dos cambios siguen en el borrador

#### Scenario: Petición rechazada entera
- **DADO** (GIVEN) la web de prueba con un cambio en el borrador
- **CUANDO** (WHEN) se guarda y la API responde 400 `invalid-json` con `title` `"Cuerpo no válido"`
- **ENTONCES** (THEN) se ve `"Cuerpo no válido"` junto a los botones y el cambio sigue en el borrador

### Requirement: Conflicto con otra revisión
Si otra persona ha cambiado el documento (409 `version-conflict` o versión más nueva), la web DEBE (MUST) cargar el documento actual y conservar el
borrador, con cada cambio recolocado en su línea según el historial. DEBE avisar, señalar los campos que cambió la otra persona y
apartar a la vista los cambios que ya no tienen sitio. NO DEBE reenviar nada sola.

#### Scenario: Otra persona ha borrado una línea anterior
- **DADO** (GIVEN) la web de prueba con la factura dudosa en la versión `0` y un borrador con `total` `181,50` y
  `lines[1].description` `"Tuercas M6 zincadas"`
- **CUANDO** (WHEN) se guarda, la API responde 409 con `problem-version-conflict.json`, el documento actual está en la versión `1`
  con un `REMOVE` de `lines[0]`, y se pulsa «Guardar» otra vez
- **ENTONCES** (THEN) tras el 409 se ve `"Otra persona ha revisado este documento. Tus cambios siguen aquí: compruébalos y guarda
  otra vez."`, con `"2 cambios sin guardar"`
- **Y** la segunda petición lleva `version` `1` y los cambios `total` `"181.50"` y `lines[0].description`
  `"Tuercas M6 zincadas"`

#### Scenario: El mismo campo y una línea que ya no existe
- **DADO** (GIVEN) el mismo borrador, pero con `lines[0].amount` `90,00` en lugar de la descripción
- **CUANDO** (WHEN) se guarda, la API responde 409 y la versión `1`, de `"Luis Gil"`, tiene `total` corregido a `200.00` y un `REMOVE` de `lines[0]`
- **ENTONCES** (THEN) `total` conserva `181,50` sin guardar y muestra `"Ahora vale 200,00"`
- **Y** el cambio de la línea se ve aparte, con `"Esta línea ya no existe"` y el valor `90,00`, y no se enviará

#### Scenario: El documento ya está cerrado
- **DADO** (GIVEN) la web de prueba con un cambio en el borrador
- **CUANDO** (WHEN) se guarda, la API responde 409 con `problem-review-closed.json` y el documento actual está aprobado
- **ENTONCES** (THEN) se ve `"Revisión cerrada"`, el estado `"Aprobado"` y lo que se había escrito, para copiarlo
- **Y** ya no se puede guardar, aprobar ni rechazar

### Requirement: Respuesta perdida al guardar
Si una corrección acaba sin respuesta de la API o con un 500, la web DEBE (MUST) decir que no se sabe si se ha guardado, conservar el
borrador, ofrecer «Comprobar» y recordar la petición. Al cargar una versión nueva, si la acción `version + 1` es esa petición (mismo nombre,
y mismos `op`, `path` y `newValue` en orden), DEBE quitar del borrador lo enviado, no tratarla como conflicto y
avisar si la persona había deshecho algo.

#### Scenario: La corrección sí se había guardado
- **DADO** (GIVEN) la web de prueba con la factura dudosa en la versión `0` y un borrador con `total` `181,50`, la línea 1 borrada y una línea
  nueva con la descripción `Portes` y el importe `10`
- **CUANDO** (WHEN) se guarda, la petición falla con un error de red y se pulsa «Comprobar», con el documento en la versión `1` y esa misma
  corrección de `"Ana López"` en el historial
- **ENTONCES** (THEN) primero se ve `"No se sabe si se ha guardado."`, con `"3 cambios sin guardar"`
- **Y** después hay 0 cambios sin guardar, una sola línea `"Portes"` y ningún aviso de conflicto ni de línea inexistente

#### Scenario: Se guarda otra vez sin comprobar
- **DADO** (GIVEN) el mismo borrador y la misma petición perdida
- **CUANDO** (WHEN) se pulsa «Guardar» en lugar de «Comprobar», la API responde 409 `version-conflict`, y el documento actual está en la
  versión `2`: la `1` es la corrección propia y la `2`, de `"Luis Gil"`, corrige `currency` a `EUR`
- **ENTONCES** (THEN) hay 0 cambios sin guardar, una sola línea `"Portes"` y ningún aviso de conflicto, y `currency` muestra `"EUR"`

#### Scenario: No se había guardado
- **DADO** (GIVEN) el mismo borrador y la misma petición perdida
- **CUANDO** (WHEN) se pulsa «Comprobar» y el documento sigue en la versión `0`, y después se guarda otra vez
- **ENTONCES** (THEN) siguen los 3 cambios sin guardar y la segunda petición lleva el mismo cuerpo que la primera

#### Scenario: Seguir editando antes de comprobar
- **DADO** (GIVEN) el mismo borrador y la misma petición perdida, que sí se guardó
- **CUANDO** (WHEN) se cambia el importe de la línea nueva a `12`, se pone `currency` en `EUR` y se pulsa «Comprobar»
- **ENTONCES** (THEN) quedan 2 cambios sin guardar, y al guardar la petición lleva `version` `1` y los cambios `SET` `currency` `"EUR"` y `SET`
  `lines[1].amount` `"12"`, sin ningún `ADD` ni `REMOVE`

#### Scenario: Deshacer antes de comprobar algo que sí se guardó
- **DADO** (GIVEN) el mismo borrador y la misma petición perdida, que sí se guardó, en castellano y en inglés
- **CUANDO** (WHEN) se deshacen el cambio de `total` y el borrado de la línea 1, se cambia la descripción de esa línea a `Tornillos M8` y se
  pulsa «Comprobar»
- **ENTONCES** (THEN) se ve `"Tu corrección anterior sí se guardó."` o `"Your earlier correction was saved."`, sin aviso de conflicto, y
  `total` muestra el valor corregido, 181,50
- **Y** `Tornillos M8` se ve aparte, con `"Esta línea ya no existe"` en castellano, y hay 0 cambios sin guardar

#### Scenario: La versión siguiente es de otra persona
- **DADO** (GIVEN) la web de prueba con la factura dudosa y `total` `181,50` en el borrador, cuya petición se perdió sin llegar a la API
- **CUANDO** (WHEN) se pulsa «Comprobar» y la versión `1` es de `"Luis Gil"`, con `total` corregido a `200.00`
- **ENTONCES** (THEN) se ve el aviso de conflicto, y `total` conserva `181,50` sin guardar con `"Ahora vale 200,00"`

### Requirement: Respuesta perdida al cerrar la revisión
Si una aprobación o un rechazo acaba sin respuesta de la API o con un 500, el diálogo DEBE (MUST) seguir abierto, decir que no se sabe si se
ha guardado y ofrecer «Comprobar». Si la acción `version + 1` es la enviada (mismo tipo, nombre y motivo), DEBE mostrar el documento cerrado
sin aviso de conflicto, también tras un 409. Si la versión no ha cambiado, DEBE poder confirmarse otra vez.

#### Scenario: La aprobación sí se había guardado
- **DADO** (GIVEN) la web de prueba con la factura completa en la versión `0` y una aprobación sin motivo que falla con un error de red
- **CUANDO** (WHEN), por separado, se pulsa «Comprobar», y se confirma otra vez y la API responde 409 con `problem-review-closed.json`; en los
  dos casos el documento actual está aprobado por `"Ana López"` en la versión `1`, con motivo `null`
- **ENTONCES** (THEN) en los dos el diálogo se cierra, el estado es `"Aprobado"` y no se ve `"Revisión cerrada"` ni el aviso de conflicto

#### Scenario: El rechazo no se había guardado
- **DADO** (GIVEN) la web de prueba con la factura completa y un rechazo con el motivo `"Duplicada"` que falla con un 502 en HTML
- **CUANDO** (WHEN) se pulsa «Comprobar» y el documento sigue en la versión `0`
- **ENTONCES** (THEN) el diálogo sigue abierto con `"Duplicada"`, y al confirmar se envía otra vez con `version` `0`

### Requirement: Aviso antes de perder el borrador
Con cambios sin guardar, la web DEBE (MUST) pedir confirmación antes de cambiar de ruta, y el navegador antes de recargar o cerrar.
Cambiar de idioma o de tema NO DEBE perder el borrador.

#### Scenario: Salir con cambios
- **DADO** (GIVEN) la web de prueba con un cambio en el borrador
- **CUANDO** (WHEN) se pulsa «Documentos», se elige «Seguir aquí», se vuelve a pulsar y se elige «Salir sin guardar»
- **ENTONCES** (THEN) la primera vez se sigue en el detalle con el cambio, y la segunda se llega a la lista
- **Y** con el borrador vacío no hay ninguna pregunta, y con cambios, el evento `beforeunload` queda cancelado

#### Scenario: Cambiar de idioma con un borrador
- **DADO** (GIVEN) la web de prueba en castellano con `total` `1234,50` y `taxableBase` `1.234`, que no es válido, en el borrador
- **CUANDO** (WHEN) se cambia a inglés
- **ENTONCES** (THEN) los controles muestran `1234.50` y `1.234`, y los dos siguen sin guardar
- **Y** `taxableBase` sigue con error, ahora `"Type it again: 1234 or 1.234. It was unclear in the other language."`, y no se puede guardar
- **Y** al escribir `1234` en `taxableBase` y guardar, los valores enviados son `"1234"` y `"1234.50"`

### Requirement: Aprobar
Aprobar DEBE (MUST) pedir confirmación en un diálogo que avise de que no se puede deshacer. El motivo DEBE ser obligatorio si
`review.validation.decision` no es `VALID`, y opcional si lo es. Con cambios sin guardar, aprobar y rechazar NO DEBEN estar
disponibles, y la pantalla DEBE decir por qué.

#### Scenario: Aprobar con errores
- **DADO** (GIVEN) la web de prueba con la factura dudosa
- **CUANDO** (WHEN) se pulsa «Aprobar», se confirma sin motivo y después con `"El papel está mal sumado"`
- **ENTONCES** (THEN) el diálogo muestra `"No se puede deshacer."` y la incidencia que queda
- **Y** la primera vez no hay petición y el motivo muestra su error; la segunda hay `POST …/review/approval` con `{"version": 0,
  "reviewer": "Ana López", "reason": "El papel está mal sumado"}`

#### Scenario: Aprobar sin errores
- **DADO** (GIVEN) la web de prueba con la factura completa
- **CUANDO** (WHEN) se pulsa «Aprobar», se cancela, y después se aprueba sin motivo
- **ENTONCES** (THEN) al cancelar no hay ninguna petición
- **Y** al confirmar, el cuerpo es `{"version": 0, "reviewer": "Ana López"}` y el estado pasa a `"Aprobado"`

#### Scenario: Con cambios sin guardar
- **DADO** (GIVEN) la web de prueba con un cambio en el borrador
- **CUANDO** (WHEN) se pulsan «Aprobar» y «Rechazar»
- **ENTONCES** (THEN) no se abre ningún diálogo y se ve `"Guarda o descarta los cambios antes de cerrar la revisión."`

### Requirement: Cerrar solo la versión que se ha visto
Aprobar y rechazar DEBEN (MUST) enviar la versión que se veía al abrir el diálogo. Si llega otra más nueva con el diálogo abierto, DEBE
cerrarse, avisar de que el documento ha cambiado y conservar el motivo, sin enviar nada. Una respuesta con una versión menor que la mostrada
DEBE descartarse.

#### Scenario: Versión nueva con el diálogo abierto
- **DADO** (GIVEN) la web de prueba con la factura dudosa en la versión `0` y la recarga por un cambio de idioma a inglés retenida
- **CUANDO** (WHEN) se abre el diálogo de aprobación, se escribe el motivo `"Checked"`, y llega el documento en la versión `1`, con `total`
  corregido a `200.00` por `"Luis Gil"`
- **ENTONCES** (THEN) el diálogo se cierra, se ve `"The document changed while you were deciding. Check it before closing the review."` y no
  hay ningún `POST`
- **Y** al volver a abrirlo, el motivo es `"Checked"`, y al confirmar se envía `version` `1`

### Requirement: Peticiones sin Internet y sin repeticiones
Las consultas y las acciones DEBEN (MUST) enviarse aunque el navegador crea que no hay conexión, porque la API es local. Ninguna DEBE
repetirse sola si falla. El detalle NO DEBE recargarse al volver a la ventana; la lista, sí.

#### Scenario: Navegador sin conexión
- **DADO** (GIVEN) la web de prueba con `navigator.onLine` `false` y la factura completa
- **CUANDO** (WHEN) se abre, se aprueba y la API responde 500 con `internal-error`, y pasan 60 s
- **ENTONCES** (THEN) hay una petición del documento y una única `POST …/review/approval`

#### Scenario: Volver a la ventana
- **DADO** (GIVEN) la web de prueba con la lista abierta y, por separado, con la factura completa abierta
- **CUANDO** (WHEN) la ventana pierde el foco y lo recupera
- **ENTONCES** (THEN) la lista se pide otra vez y el documento no

### Requirement: Rechazar
Rechazar DEBE (MUST) pedir confirmación en un diálogo que avise de que no se puede deshacer, y exigir siempre un motivo, de 500
caracteres como máximo. Si la API responde un conflicto, el motivo escrito DEBE conservarse.

#### Scenario: Rechazar una factura válida
- **DADO** (GIVEN) la web de prueba con la factura completa
- **CUANDO** (WHEN) se pulsa «Rechazar», se confirma con el motivo `"   "` y después con `"Factura de otra empresa"`
- **ENTONCES** (THEN) la primera vez no hay petición y el motivo muestra su error
- **Y** la segunda hay `POST …/review/rejection` con ese motivo, y el estado pasa a `"Rechazado"`

#### Scenario: Conflicto al rechazar
- **DADO** (GIVEN) la web de prueba con la factura completa en la versión `0`
- **CUANDO** (WHEN) se rechaza con `"Duplicada"`, la API responde 409 `version-conflict` por una corrección de `"Luis Gil"`, y se vuelve a pulsar «Rechazar»
- **ENTONCES** (THEN) tras el 409 se carga el documento, el diálogo se cierra y se ve
  `"El documento ha cambiado mientras decidías. Compruébalo antes de cerrar la revisión."`
- **Y** el diálogo se abre con `"Duplicada"` ya escrito y, al confirmar, envía la versión nueva

### Requirement: Documento sin extracción
Un documento no soportado, ambiguo o sin texto DEBE (MUST) mostrar el PDF, el resultado y el motivo de la clasificación si lo hay.
Solo DEBE ofrecer rechazarlo, y explicar por qué no hay datos que corregir.

#### Scenario: Los tres casos
- **DADO** (GIVEN) la web de prueba con `unsupported.json`, `ambiguous.json` y `no-text.json`
- **CUANDO** (WHEN) se abre cada uno
- **ENTONCES** (THEN) los tres ofrecen «Rechazar» y no tienen «Aprobar», «Guardar» ni «Corregir»
- **Y** los dos primeros muestran el `reason` de la clasificación, y el tercero, `"El PDF no tiene texto que leer"`

### Requirement: Documento cerrado
Un documento aprobado o rechazado DEBE (MUST) mostrarse sin ningún control para cambiarlo, con quién lo cerró, cuándo y el motivo.

#### Scenario: Factura aprobada
- **DADO** (GIVEN) la web de prueba con la factura revisada
- **CUANDO** (WHEN) se abre
- **ENTONCES** (THEN) se ven `"Aprobado"`, el nombre y el motivo de la aprobación, y no hay ningún «Corregir», «Aprobar» ni
  «Rechazar»

### Requirement: Historial de la revisión
El detalle DEBE (MUST) mostrar todas las acciones, de la más reciente a la más antigua, con el tipo, el nombre, la fecha, el motivo
y cada cambio con el nombre del campo y sus valores anterior y nuevo en el formato del idioma. DEBE avisar de que nadie comprueba
el nombre.

#### Scenario: Corrección y aprobación
- **DADO** (GIVEN) la web de prueba con la factura revisada
- **CUANDO** (WHEN) se abre el historial
- **ENTONCES** (THEN) la primera acción es la aprobación, con su motivo, y la segunda, la corrección
- **Y** la corrección muestra `total` de `"180,00"` a `"181,50"`, la línea 1 borrada con `"Tornillos M6"` y una línea añadida
- **Y** se ve `"Nadie comprueba este nombre: no es una firma."`

### Requirement: Datos del LLM
El detalle DEBE (MUST) mostrar cada llamada al LLM con su etapa, proveedor, modelo, versión del prompt, tokens de entrada y salida,
latencia y coste estimado, y los totales. Un coste desconocido DEBE decirlo, no mostrarse como 0. Sin llamadas, DEBE decir que la
IA no se ha usado.

#### Scenario: Dos llamadas, una sin precio
- **DADO** (GIVEN) la web de prueba con la factura completa, pero con `estimatedCostUsd` `null` en la segunda llamada y en el total
- **CUANDO** (WHEN) se abren los datos de la IA
- **ENTONCES** (THEN) la primera llamada muestra `"claude-haiku-5-5"`, `"classification/v1"`, `"1.000"`, `"50"`, `"0,8 s"` y
  `"0,000125 US$"`
- **Y** la segunda y el total muestran `"Coste desconocido"`

#### Scenario: Sin llamadas
- **DADO** (GIVEN) la web de prueba con `no-text.json`
- **CUANDO** (WHEN) se abren los datos de la IA
- **ENTONCES** (THEN) se ve `"La IA no se ha usado"` y no hay ninguna tabla

### Requirement: Nombre de quien revisa
El nombre DEBE (MUST) ser un texto de 1 a 80 caracteres que se conserva entre acciones mientras la página está abierta. Solo DEBE
guardarse en el navegador si la persona marca «Recordar mi nombre», y desmarcarlo DEBE borrarlo.

#### Scenario: Recordar y olvidar
- **DADO** (GIVEN) la web de prueba
- **CUANDO** (WHEN) se guarda una corrección como `"Ana López"` sin marcar la casilla, se marca, se vuelve a montar la web, y se
  desmarca
- **ENTONCES** (THEN) `docintel.reviewer` no existe al principio, vale `"Ana López"` al marcarla y deja de existir al desmarcarla
- **Y** al volver a montar la web, el nombre ya está escrito

### Requirement: Revisión completa contra el backend real
La web DEBE (MUST) permitir el recorrido completo contra la API real, en Chromium y en Firefox, sin llamar al LLM real.

#### Scenario: De la subida a la aprobación
- **DADO** (GIVEN) la web real y una factura nueva con el total `180,00` mal extraído
- **CUANDO** (WHEN) se sube, se abre desde el resultado, se corrige `total` a `181,50`, se borra la línea 2, se deshace el borrado,
  se guarda y se aprueba sin motivo
- **ENTONCES** (THEN) `GET /api/documents/{id}` tiene `review.status` `"APPROVED"`, `review.version` `2` y
  `review.extraction.fields.total.value` `"181.50"`
- **Y** la lista filtrada por «Aprobados» contiene el documento

#### Scenario: Dos ventanas a la vez
- **DADO** (GIVEN) la web real con la misma factura dudosa abierta en dos ventanas
- **CUANDO** (WHEN) la primera guarda `currency` `EUR`, y la segunda guarda `total` `181,50`, recibe el conflicto y guarda otra vez
- **ENTONCES** (THEN) el documento queda en la versión `2`, con `currency` `"EUR"` y `total` `"181.50"`
