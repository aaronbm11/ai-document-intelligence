# web-upload Specification

## Purpose

Define la subida de un PDF desde la web y la pantalla que muestra su procesado en directo, con los pasos reales que avisa el
backend (`processing-progress`). «La web de prueba», «la web real» y los ficheros del contrato son los de `web-app`. **«El
tique»** es la parte de la pantalla que añade una línea con cada paso.

## Requirements

### Requirement: Elegir un PDF
La pantalla de subida DEBE (MUST) admitir un PDF arrastrado o elegido con un botón, también con el teclado. Con varios ficheros
DEBE avisar y no quedarse con ninguno. Elegir un fichero NO DEBE enviarlo: se envía al pulsar «Procesar documento».

#### Scenario: Elegir y procesar
- **DADO** (GIVEN) la web de prueba en `/`
- **CUANDO** (WHEN) se elige `factura.pdf`, de 18 432 bytes que empiezan por `%PDF-`, y después se pulsa «Procesar documento»
- **ENTONCES** (THEN) al elegirlo se ven `"factura.pdf"` y su tamaño, y no hay ninguna petición
- **Y** al pulsar hay una única petición, `POST /api/documents`, con `Accept` `text/event-stream`, `Accept-Language` `es` y el
  fichero en la parte `file` de un `FormData`

#### Scenario: Varios ficheros
- **DADO** (GIVEN) la web de prueba en `/`
- **CUANDO** (WHEN) se sueltan `a.pdf` y `b.pdf` a la vez
- **ENTONCES** (THEN) se ve `"Sube los PDF de uno en uno."`, no hay ningún fichero elegido y no hay peticiones

### Requirement: Un clic, una sola petición
«Procesar documento», «Reintentar» y «Volver a enviar» DEBEN (MUST) hacer una única petición aunque se pulsen varias veces seguidas. El
envío DEBE salir del propio clic, nunca de montar o volver a pintar la pantalla.

#### Scenario: Doble pulsación en los tres botones
- **DADO** (GIVEN) la web de prueba dentro de `StrictMode`, con la primera subida terminada en `stream-timeout.txt` y la segunda cortada
  sin evento final
- **CUANDO** (WHEN) se pulsan, dos veces seguidas en el mismo instante cada uno, «Procesar documento», después «Reintentar» y después
  «Volver a enviar»
- **ENTONCES** (THEN) tras cada par de pulsaciones hay, en total, 1, 2 y 3 peticiones `POST /api/documents`

### Requirement: Comprobación previa del fichero
Antes de permitir el envío, la web DEBE (MUST) comprobar que el fichero empieza por `%PDF-` y que no supera 10 485 760 bytes. NO
DEBE fiarse de la extensión ni del tipo que declara el navegador. Si no lo cumple, DEBE decir el motivo y no enviar nada.

#### Scenario: Ficheros no válidos
- **DADO** (GIVEN) la web de prueba en `/`
- **CUANDO** (WHEN) se eligen, por separado:
  - `factura.pdf`, con los bytes `PK\u0003\u0004` y tipo `application/pdf`;
  - `vacio.pdf`, de 0 bytes;
  - `grande.pdf`, de 10 485 761 bytes que empiezan por `%PDF-`
- **ENTONCES** (THEN) se ven `"Este fichero no es un PDF."`, `"Este fichero no es un PDF."` y `"El PDF supera los 10 MB."`
- **Y** «Procesar documento» no está disponible y no hay peticiones

#### Scenario: Ficheros en el límite
- **DADO** (GIVEN) la web de prueba en `/`
- **CUANDO** (WHEN) se eligen, por separado, `limite.pdf`, de 10 485 760 bytes que empiezan por `%PDF-`, y `escaneo`, sin
  extensión ni tipo, que también empieza por `%PDF-`
- **ENTONCES** (THEN) los dos se pueden procesar

### Requirement: Aviso de coste
Antes de enviar un PDF, la pantalla DEBE (MUST) avisar de que un documento nuevo usa la API de Claude y cuesta dinero, y de que
uno ya guardado no vuelve a usarla.

#### Scenario: Aviso visible en los dos idiomas
- **DADO** (GIVEN) la web de prueba en `/`, en castellano y en inglés
- **CUANDO** (WHEN) se muestra la pantalla, antes de elegir un fichero y después
- **ENTONCES** (THEN) se ve `"Un documento nuevo usa la API de Claude y cuesta dinero."` y
  `"A new document uses the Claude API and costs money."`, respectivamente

### Requirement: Lectura del flujo de eventos
La web DEBE (MUST) leer los eventos con `fetch` a medida que llegan, sea cual sea el corte de los fragmentos. DEBE admitir los
finales de línea `\n`, `\r\n` y `\r`, y varias líneas `data:` en un evento. DEBE ignorar los comentarios y los eventos, pasos y
campos que no conoce.

#### Scenario: Fragmentos de un byte
- **DADO** (GIVEN) `stream-invoice.txt`, con caracteres de varios bytes como `Nº`
- **CUANDO** (WHEN) el lector lo recibe entero, en fragmentos de 1 byte y en fragmentos de 7 bytes
- **ENTONCES** (THEN) los tres resultados son iguales: 4 eventos `step` y un `document`, con el texto
  `"FACTURA Nº F-2026/001"` intacto

#### Scenario: Cosas desconocidas
- **DADO** (GIVEN) un flujo con un comentario `: latido`, un evento `aviso` con datos `x`, un `step` con
  `{"step": "TRANSLATION"}`, un `step` con `{"step": "PDF_READING", "futuro": 1}` y el evento `document` de
  `stream-duplicate.txt`
- **CUANDO** (WHEN) el lector lo procesa
- **ENTONCES** (THEN) entrega solo `PDF_READING` y `document`, sin ningún error

#### Scenario: Otros finales de línea
- **DADO** (GIVEN) el evento `event: step`, con `data: {"step":` y `data: "PDF_READING"}` en dos líneas
- **CUANDO** (WHEN) llega con `\r\n` cortado entre `\r` y `\n`, y con `\r`
- **ENTONCES** (THEN) en los dos casos el lector entrega un único `PDF_READING`

### Requirement: Pasos reales en el tique
Cada evento `step` DEBE (MUST) añadir su línea al tique en cuanto llega y dar por terminada la anterior. El tique DEBE mostrar el
modelo en los pasos del LLM, el tipo detectado en la extracción y la página en el OCR. NO DEBE mostrar porcentajes, tiempos
estimados, pasos que no hayan llegado ni retrasar los que llegan.

#### Scenario: Factura paso a paso
- **DADO** (GIVEN) la web de prueba con un flujo que el test entrega evento a evento
- **CUANDO** (WHEN) se procesa `factura.pdf` y llegan, uno a uno, los pasos de `stream-invoice.txt`
- **ENTONCES** (THEN) el tique tiene 0, 1, 2, 3 y 4 líneas de pasos, y la última es siempre la que está en curso
- **Y** las líneas son, en orden, `"Leyendo el PDF"`, `"Decidiendo qué documento es"` con `"claude-haiku-5-5"`,
  `"Extrayendo los datos"` con `"Factura"` y `"claude-opus-5-5"`, y `"Comprobando sumas, fechas y citas"`
- **Y** en ningún momento se ve el carácter `%`

#### Scenario: OCR y modelo desconocido
- **DADO** (GIVEN) la web de prueba
- **CUANDO** (WHEN) llegan `{"step": "OCR", "page": 1, "pageCount": 3}`, `{"step": "OCR", "page": 2, "pageCount": 3}` y
  `{"step": "CLASSIFICATION", "provider": null, "model": null}`
- **ENTONCES** (THEN) el OCR ocupa una sola línea, que pasa de `"Reconociendo texto · página 1 de 3"` a
  `"Reconociendo texto · página 2 de 3"`
- **Y** la línea de la clasificación contiene `"Modelo no indicado"`

#### Scenario: Eventos en directo a través del servidor web
- **DADO** (GIVEN) la web real, donde el LLM falso tarda 1,5 s en cada llamada, y un PDF de 3 páginas con una factura en la 1 y
  solo la 2 escaneada
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) se ve en curso, por separado, `"Decidiendo qué documento es"` y después `"Extrayendo los datos"`
- **Y** al terminar, el tique conserva la línea `"Reconociendo texto · página 2 de 3"`

### Requirement: Tiempo transcurrido
La pantalla DEBE (MUST) mostrar el tiempo real desde que se envió el PDF y el de la línea en curso. Cada línea terminada DEBE
conservar su duración, y al acabar todos los contadores DEBEN pararse.

#### Scenario: Contadores
- **DADO** (GIVEN) la web de prueba con un reloj controlado
- **CUANDO** (WHEN) `PDF_READING` llega al segundo 1, `CLASSIFICATION` al 1,2 y `document` al 4,7, y pasan 10 s más
- **ENTONCES** (THEN) las líneas terminadas muestran `"0,2 s"` y `"3,5 s"`, y el total se queda en `"00:04"`

### Requirement: Resultado del procesado
Con el evento `document`, la pantalla DEBE (MUST) mostrar el resultado sin cambiar de ruta: tipo y estado, tiempo, tokens y coste
del documento, y un enlace a su detalle. DEBE distinguir los documentos no soportados, ambiguos y sin texto. En uno ya guardado,
DEBE presentar el coste como el del procesado original. El foco DEBE pasar al título del resultado.

#### Scenario: Factura nueva
- **DADO** (GIVEN) la web de prueba con `stream-invoice.txt`
- **CUANDO** (WHEN) termina el flujo
- **ENTONCES** (THEN) se ven `"Factura"`, `"Datos coherentes"`, `"2.600 tokens"` y `"0,011925 US$"`
- **Y** «Revisar documento» lleva a `/documents/{id}`, la ruta sigue siendo `/` y el foco está en el título del resultado

#### Scenario: Duplicado
- **DADO** (GIVEN) la web de prueba con `stream-duplicate.txt`
- **CUANDO** (WHEN) termina el flujo
- **ENTONCES** (THEN) el tique no tiene ninguna línea de paso y se ve `"Ya estaba guardado. No se ha vuelto a usar la IA."`
- **Y** `"2.600 tokens"` y `"0,011925 US$"` están bajo `"Procesado original"`, y «Revisar documento» lleva al documento guardado

#### Scenario: Documentos sin extracción
- **DADO** (GIVEN) la web de prueba con flujos que terminan, por separado, en `unsupported.json`, `ambiguous.json` y
  `no-text.json`
- **CUANDO** (WHEN) termina cada uno
- **ENTONCES** (THEN) se ve `"No es una factura ni un albarán"` con el motivo de la clasificación,
  `"Puede ser una factura o un albarán"` con el motivo, y `"El PDF no tiene texto que leer"` con `"La IA no se ha usado"`
- **Y** ninguno se muestra como un error

### Requirement: Errores del procesado
Un evento `error` o una respuesta de error DEBE (MUST) mostrar el título y el detalle de la API y dejar visibles los pasos que sí
ocurrieron. DEBE ofrecer reintentar con el mismo fichero si `retryable` es `true`, si el estado es 500 o si no se ha podido
contactar con el servidor. En los demás casos, solo elegir otro fichero. NO DEBE reintentar sin que la persona lo pida.

#### Scenario: Error que se puede reintentar
- **DADO** (GIVEN) la web de prueba con `stream-timeout.txt`, que falla al extraer, y después `stream-invoice.txt`
- **CUANDO** (WHEN) termina el primer flujo, pasan 60 s y se pulsa «Reintentar»
- **ENTONCES** (THEN) se ve `"Tiempo agotado con el proveedor de LLM"` y la línea `"Extrayendo los datos"` marcada como fallida
- **Y** hasta pulsar solo hay 1 petición; al pulsar hay una segunda con el mismo fichero, que termina en el resultado

#### Scenario: Error que no se puede reintentar
- **DADO** (GIVEN) la web de prueba con un flujo que termina en `error` con los datos de `problem-llm-not-configured.json`
- **CUANDO** (WHEN) termina
- **ENTONCES** (THEN) se ve `"Proveedor de LLM no configurado"` y «Elegir otro PDF», y no hay ningún botón «Reintentar»

#### Scenario: Error antes del flujo
- **DADO** (GIVEN) la web de prueba, donde `POST /api/documents` responde, por separado, 413 con
  `problem-file-too-large.json`, y 502 con HTML
- **CUANDO** (WHEN) se procesa un PDF
- **ENTONCES** (THEN) se ve `"Fichero demasiado grande"` sin «Reintentar», y `"No se puede contactar con el servidor."` con
  «Reintentar»

### Requirement: Evento final fuera del contrato
Si el evento `document` no cumple el contrato, la pantalla DEBE (MUST) decir que el documento se ha guardado pero que no entiende la
respuesta, y enlazar la lista. Si no lo cumple el evento `error`, DEBE mostrar el texto de respuesta inesperada. En ninguno de los dos
casos DEBE ofrecer enviar otra vez el fichero.

#### Scenario: Evento final incompleto
- **DADO** (GIVEN) la web de prueba con flujos que terminan, por separado, en `document` con `{"created": true, "location": null}` y en
  `error` con `{"a": 1}`
- **CUANDO** (WHEN) termina cada uno
- **ENTONCES** (THEN) el primero muestra `"El documento se ha guardado, pero esta página no entiende la respuesta."` y un enlace a
  `/documents`
- **Y** el segundo, `"El servidor ha respondido algo que esta página no entiende."`
- **Y** ninguno tiene «Reintentar» ni «Volver a enviar»

### Requirement: Conexión cortada
Si el flujo termina o falla sin evento final, la pantalla DEBE (MUST) decir que no se sabe si el documento se ha guardado. DEBE
ofrecer ver la lista y volver a enviar el mismo PDF, y avisar de que reenviarlo puede costar dinero si el primero aún no ha
terminado.

#### Scenario: Flujo sin evento final
- **DADO** (GIVEN) la web de prueba
- **CUANDO** (WHEN) llegan `PDF_READING` y `CLASSIFICATION` y, por separado, el flujo se cierra y la lectura falla con un error
  de red
- **ENTONCES** (THEN) en los dos casos se ve `"Se ha perdido la conexión"`, con «Ver la lista» y «Volver a enviar»
- **Y** se avisa del posible coste y no hay ninguna petición nueva sin pulsar

### Requirement: Salir durante el procesado
Cambiar de pantalla NO DEBE (MUST NOT) cortar la subida. La cabecera DEBE mostrar el paso actual y, al terminar, el resultado,
con un enlace de vuelta. La pantalla DEBE decir que se puede salir sin cancelar el procesado. Recargar o cerrar la página tampoco
lo cancela, porque lo termina el backend.

#### Scenario: Ir a la lista y volver
- **DADO** (GIVEN) la web de prueba con un procesado en `CLASSIFICATION`
- **CUANDO** (WHEN) se abre «Documentos», llegan `EXTRACTION`, `VALIDATION` y `document`, y se pulsa el indicador de la cabecera
- **ENTONCES** (THEN) la petición de subida no se ha cancelado, y la cabecera pasa de `"Decidiendo qué documento es"` a
  `"Extrayendo los datos"` y a `"Documento listo"`
- **Y** la lista se vuelve a pedir al terminar, y al volver se ve el resultado completo

#### Scenario: Recargar a mitad
- **DADO** (GIVEN) la web real con una factura nueva en `"Decidiendo qué documento es"`
- **CUANDO** (WHEN) se recarga la página y se abre la lista, que se vuelve a pedir durante 15 s como máximo
- **ENTONCES** (THEN) la factura aparece en la lista, y volver a subirla da `"Ya estaba guardado. No se ha vuelto a usar la IA."`

### Requirement: Una subida cada vez
Mientras hay una subida en curso, la web NO DEBE (MUST NOT) permitir empezar otra. La ruta `/` DEBE mostrar la que está en curso.

#### Scenario: Volver a la subida
- **DADO** (GIVEN) la web de prueba con un procesado en curso
- **CUANDO** (WHEN) se abre «Documentos» y después «Subir»
- **ENTONCES** (THEN) se ve el procesado en curso y no hay ningún control para elegir otro fichero
- **Y** cuando termina, «Subir otro PDF» deja la pantalla como al principio

### Requirement: Anuncios del procesado
Cada paso nuevo y el resultado DEBEN (MUST) anunciarse a los lectores de pantalla en una región activa. Los contadores de tiempo
NO DEBEN anunciarse.

#### Scenario: Región activa
- **DADO** (GIVEN) la web de prueba con un reloj controlado
- **CUANDO** (WHEN) llega `CLASSIFICATION`, pasan 5 s y llega `document`
- **ENTONCES** (THEN) la región `role="status"` contiene `"Decidiendo qué documento es, claude-haiku-5-5"`, no cambia durante
  esos 5 s y después contiene el resultado

### Requirement: Páginas del PDF en la pantalla de carga
La hoja DEBE (MUST) mostrar las páginas del propio fichero, dibujadas en el navegador, y la del OCR en curso. Con el resultado,
DEBE subrayar solo citas reales de la página 1 que localice. Si el PDF no se puede dibujar, DEBE mostrar una silueta, y el
procesado NO DEBE verse afectado.

#### Scenario: Citas reales al terminar
- **DADO** (GIVEN) la web real y una factura nueva
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) durante el procesado la hoja tiene la página 1 dibujada y ningún subrayado
- **Y** al terminar hay un subrayado sobre el texto `"TOTAL 181,50"`

#### Scenario: PDF dañado
- **DADO** (GIVEN) la web real y un fichero con `%PDF-1.7\n` seguido de 1 000 bytes `0x00`
- **CUANDO** (WHEN) se procesa
- **ENTONCES** (THEN) la hoja es una silueta y la pantalla termina en `"PDF ilegible"`, con el detalle de la API
