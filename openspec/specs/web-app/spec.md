# web-app Specification

## Purpose

Define lo común a todas las pantallas de la aplicación web: el contrato con la API, los errores, los idiomas, los formatos,
las rutas, el tema, la accesibilidad y la seguridad. En sus escenarios y en los de `web-upload`, `web-document-list` y
`web-review`:

- **«La web de prueba»** es la aplicación montada en jsdom, con un `fetch` simulado que responde lo que dice cada escenario y
  anota las peticiones. Empieza en castellano y con el almacenamiento del navegador vacío.
- **«La web real»** es la aplicación abierta en un navegador contra el entorno de extremo a extremo de `local-deployment`.
  Nunca llama al LLM real.
- **Los ficheros del contrato** son los de `frontend/contract/`. «La factura completa», «la factura dudosa», «la factura con
  incidencias», «la factura revisada» y «el albarán» son `invoice-valid.json`, `invoice-doubtful.json`, `invoice-issues.json`,
  `invoice-reviewed.json` y `delivery-note.json`.
- En los textos comparados, los espacios U+00A0 y U+202F que pone `Intl` cuentan como espacios normales.
- Los textos de la interfaz son los de la decisión 13 del diseño de `add-web-ui`, y los iconos, los de la decisión 11.

## Requirements

### Requirement: Contrato con la API
Un test del backend DEBE (MUST) generar los ficheros del contrato con respuestas reales de la API y fallar si difieren de los
guardados. El frontend DEBE validar cada uno con su esquema sin perder ninguna clave, y sus enumerados, sus campos y su tamaño
máximo DEBEN ser los de `catalog.json`.

#### Scenario: Ficheros al día con el backend
- **DADO** (GIVEN) los ficheros del contrato guardados en el repositorio
- **CUANDO** (WHEN) un test JUnit genera cada respuesta, con los ids, los tamaños y las duraciones sustituidos por valores fijos
- **ENTONCES** (THEN) cada fichero es igual a su respuesta, en comparación JSON estricta, o de texto en los `stream-*.txt`
- **Y** en `frontend/contract/` no hay ningún fichero que el test no genere

#### Scenario: Esquemas que aceptan las respuestas reales
- **DADO** (GIVEN) todos los ficheros del contrato
- **CUANDO** (WHEN) el frontend valida cada JSON, y cada dato de cada flujo, con el esquema que usa la aplicación
- **ENTONCES** (THEN) ninguno falla y el resultado de cada validación es igual al original, con las mismas claves

#### Scenario: Catálogo igual en los dos lados
- **DADO** (GIVEN) `catalog.json`
- **CUANDO** (WHEN) se compara con los enumerados y los campos que conoce el frontend
- **ENTONCES** (THEN) los valores de cada enumerado son los mismos
- **Y** los campos de `INVOICE` y de `DELIVERY_NOTE` son los mismos, y cada uno tiene el control de su tipo: número, fecha,
  entero, sí o ausente, moneda, NIF o texto
- **Y** el tamaño máximo del frontend es `10485760` y el número máximo de páginas, `50`

### Requirement: Errores de la API
Si una petición falla con Problem Details, la web DEBE (MUST) mostrar su `title` y su `detail`. Con otro cuerpo o sin
respuesta, DEBE mostrar su propio texto. Si la respuesta no cumple el contrato, DEBE decirlo en lugar de mostrar datos
incompletos. NO DEBE enseñar HTML, trazas ni el cuerpo recibido. Un fallo al leer DEBE ofrecer «Reintentar».

#### Scenario: Problem Details
- **DADO** (GIVEN) la web de prueba, con `problem-document-not-found.json` y código 404 en `GET /api/documents/{id}`
- **CUANDO** (WHEN) se abre `/documents/3f2b8c1e-0000-4000-8000-000000000000`
- **ENTONCES** (THEN) se ve `"Documento no encontrado"` y `"No existe ningún documento con ese identificador."`, con un enlace a
  `/documents`

#### Scenario: Servidor parado
- **DADO** (GIVEN) la web de prueba, donde `GET /api/documents` responde, por separado, 502 con
  `<html><h1>502 Bad Gateway</h1></html>` y un error de red
- **CUANDO** (WHEN) se abre `/documents`
- **ENTONCES** (THEN) en los dos casos se ve `"No se puede contactar con el servidor."` y no se ve `"Bad Gateway"`
- **Y** al pulsar «Reintentar» con la API ya disponible se ve la lista

#### Scenario: Respuesta fuera del contrato
- **DADO** (GIVEN) la web de prueba, donde el documento es la factura completa sin la clave `review`
- **CUANDO** (WHEN) se abre su detalle
- **ENTONCES** (THEN) se ve `"El servidor ha respondido algo que esta página no entiende."` y no se ve `"F-2026/001"`

#### Scenario: Claves que aún no conoce
- **DADO** (GIVEN) la web de prueba, donde el documento es la factura completa con la clave añadida `"futuro": {"a": 1}`
- **CUANDO** (WHEN) se abre su detalle
- **ENTONCES** (THEN) se ve con normalidad, con el número `"F-2026/001"`

### Requirement: Idioma de la interfaz
La web DEBE (MUST) estar en castellano y en inglés. Al empezar, DEBE usar el idioma elegido antes o, si no hay, el primero del
navegador que sea `es` o `en`; si ninguno lo es, castellano. Cada petición a la API DEBE llevar `Accept-Language` con el idioma
actual. Al cambiarlo DEBE actualizar `lang`, recordar la elección y volver a pedir los datos visibles.

#### Scenario: Idioma inicial
- **DADO** (GIVEN) la web de prueba con los idiomas del navegador, por separado, `["en-GB", "es"]`, `["fr-FR", "en"]` y
  `["de-DE"]`
- **CUANDO** (WHEN) se abre `/documents`
- **ENTONCES** (THEN) `<html lang>` y el `Accept-Language` de la petición son, respectivamente, `en`, `en` y `es`

#### Scenario: Cambiar de idioma en un documento
- **DADO** (GIVEN) la web de prueba con la factura dudosa abierta en castellano
- **CUANDO** (WHEN) se elige inglés y la API responde el mismo documento con el mensaje
  `"The total (180.00) does not match base + VAT − withholding (181.50)."`
- **ENTONCES** (THEN) hay una petición nueva del documento con `Accept-Language` `en`, y se ve ese mensaje
- **Y** al volver a montar la web, el idioma sigue siendo inglés

### Requirement: Tablas de textos de la interfaz
Las tablas `es` y `en` DEBEN (MUST) tener las mismas claves, ningún texto en blanco y los mismos parámetros en cada clave.

#### Scenario: Mismas claves y parámetros
- **DADO** (GIVEN) las dos tablas de textos
- **CUANDO** (WHEN) se comparan
- **ENTONCES** (THEN) tienen las mismas claves, ningún valor está vacío o en blanco y cada par de textos usa los mismos
  parámetros

### Requirement: Formato de números e importes
La web DEBE (MUST) mostrar los decimales en el formato del idioma a partir de la cadena de la API, sin convertirlos a `number`,
con separador de miles y sin perder cifras. Los importes DEBEN tener 2 decimales como mínimo y el símbolo de `currency` solo si
ese campo tiene valor.

#### Scenario: Importes en los dos idiomas
- **DADO** (GIVEN) los importes `"1234567890.12"`, `"1234.5"` y `"999999999999999.123456"`, sin moneda, y `"181.50"` con `EUR`
- **CUANDO** (WHEN) se formatean
- **ENTONCES** (THEN) en castellano son `"1.234.567.890,12"`, `"1.234,50"`, `"999.999.999.999.999,123456"` y `"181,50 €"`
- **Y** en inglés son `"1,234,567,890.12"`, `"1,234.50"`, `"999,999,999,999,999.123456"` y `"€181.50"`

#### Scenario: Cantidades, porcentajes y costes
- **DADO** (GIVEN) la cantidad `"100"`, el peso `"12.5"`, el tipo de IVA `"21"` y el coste `"0.011925"`
- **CUANDO** (WHEN) se formatean en castellano
- **ENTONCES** (THEN) son `"100"`, `"12,5"`, `"21 %"` y `"0,011925 US$"`

#### Scenario: Cifras en los mensajes de los hallazgos
- **DADO** (GIVEN) los mensajes `"El total (180.00) no coincide con base + IVA − IRPF (181.50)."` de `TOTAL_INCOHERENTE` y
  `"Valor con formato no válido: \"12.50.1\"."` de `FORMATO_INVALIDO`
- **CUANDO** (WHEN) se muestran en castellano
- **ENTONCES** (THEN) el primero es `"El total (180,00) no coincide con base + IVA − IRPF (181,50)."` y el segundo no cambia

### Requirement: Formato de fechas
La web DEBE (MUST) mostrar las fechas con el mes en letra y en el idioma actual. Una fecha sin hora NO DEBE cambiar de día por
la zona horaria. Un instante DEBE mostrarse en la zona horaria del navegador.

#### Scenario: Fecha de factura en otra zona horaria
- **DADO** (GIVEN) la zona horaria `America/New_York`, la fecha `"2026-11-27"` y el instante `"2026-12-09T02:30:00.123456Z"`
- **CUANDO** (WHEN) se formatean en castellano y en inglés
- **ENTONCES** (THEN) la fecha es `"27 nov 2026"` y `"Nov 27, 2026"`
- **Y** el instante cae en el día 8 de diciembre de 2026, a las 21:30, en los dos idiomas

### Requirement: Rutas de la web
La web DEBE (MUST) tener las rutas `/` (subida), `/documents` (lista) y `/documents/{id}` (detalle), que se pueden abrir
directamente. Otra ruta DEBE mostrar una página de «no encontrado» con un enlace a la lista. Al cambiar de ruta, DEBE actualizar
el título de la página y llevar el foco al encabezado principal.

#### Scenario: Navegar y ruta desconocida
- **DADO** (GIVEN) la web de prueba con `list.json` en la lista
- **CUANDO** (WHEN) se abre `/no-existe` y se pulsa el enlace a la lista
- **ENTONCES** (THEN) primero se ve `"Página no encontrada"` y después la lista
- **Y** tras el cambio, el título de la página empieza por `"Documentos"` y el foco está en el `h1`

### Requirement: Tema claro y oscuro
La web DEBE (MUST) ofrecer los temas claro, oscuro y el del sistema, que es el inicial. La elección DEBE recordarse y aplicarse
antes de pintar la página. La página del PDF DEBE verse igual en los dos temas.

#### Scenario: Tema recordado
- **DADO** (GIVEN) la web real con el sistema en claro
- **CUANDO** (WHEN) se abre `/`, se elige el tema oscuro y se recarga
- **ENTONCES** (THEN) el fondo es `rgb(245, 237, 227)` al abrir y `rgb(22, 16, 12)` al elegir el oscuro
- **Y** tras recargar es `rgb(22, 16, 12)` desde el primer pintado

### Requirement: Accesibilidad
Cada pantalla DEBE (MUST) pasar las reglas de axe para WCAG 2.2 A y AA en los dos temas y poder usarse solo con el teclado, con
el foco siempre visible. Ningún estado DEBE distinguirse solo por el color: cada uno lleva icono y texto. Con
`prefers-reduced-motion: reduce` NO DEBE haber animaciones en bucle ni desplazamientos animados.

#### Scenario: Sin infracciones automáticas
- **DADO** (GIVEN) la web real, en claro y en oscuro
- **CUANDO** (WHEN) se analizan con axe, con las etiquetas `wcag2a`, `wcag2aa`, `wcag21a`, `wcag21aa` y `wcag22aa`:
  - la subida vacía y con un fichero elegido;
  - el procesado en curso, terminado y con error;
  - la lista;
  - el detalle con incidencias, con un campo en edición y con el diálogo de aprobación abierto
- **ENTONCES** (THEN) ningún análisis encuentra infracciones

#### Scenario: Recorrido con el teclado
- **DADO** (GIVEN) la web real con una factura dudosa guardada
- **CUANDO** (WHEN) solo con `Tab`, `Mayús+Tab`, `Intro`, `Espacio`, `Escape` y letras se abre desde la lista, se corrige `total`
  a `181,50`, se guarda y se aprueba
- **ENTONCES** (THEN) el documento queda aprobado
- **Y** cada elemento que recibe el foco tiene un contorno visible de 2 px, y `Escape` cierra el diálogo y devuelve el foco al
  botón que lo abrió

#### Scenario: Movimiento reducido
- **DADO** (GIVEN) la web real con `prefers-reduced-motion: reduce` y un procesado en curso
- **CUANDO** (WHEN) se consulta `document.getAnimations()` durante `CLASSIFICATION` y durante `EXTRACTION`
- **ENTONCES** (THEN) no hay ninguna animación infinita, y la línea en curso del tique contiene `"En curso"`

### Requirement: Contenido que no es de confianza
Los valores, las citas, los nombres de fichero, los motivos y los mensajes DEBEN (MUST) mostrarse siempre como texto, nunca
como HTML ni como enlaces, y aislados para que un carácter bidireccional no altere el texto de alrededor. Los scripts y las
anotaciones del PDF NO DEBEN ejecutarse ni mostrarse.

#### Scenario: HTML dentro de una factura
- **DADO** (GIVEN) la web real con una factura cuyo emisor es `<img src=x onerror="window.__xss=1">` y cuyo fichero se llama
  `<b>factura.pdf`
- **CUANDO** (WHEN) se abre en la lista y en el detalle, y se elige la evidencia del emisor
- **ENTONCES** (THEN) los dos textos se ven literalmente, no hay ninguna imagen con `src` `x` y `window.__xss` es `undefined`

### Requirement: Sin terceros ni datos guardados en el navegador
La web NO DEBE (MUST NOT) pedir nada fuera de su origen ni usar analítica. En el navegador solo DEBE guardar el idioma, el tema y,
si la persona lo pide, su nombre. NO DEBE guardar datos de los documentos ni conocer la clave del LLM.

#### Scenario: Peticiones y almacenamiento del recorrido completo
- **DADO** (GIVEN) la web real y un registro de las peticiones y de los mensajes de la consola
- **CUANDO** (WHEN) se sube una factura, se abre, se elige una evidencia, se corrige un campo y se aprueba
- **ENTONCES** (THEN) todas las peticiones son al origen de la web, y la consola no tiene errores ni avisos de CSP
- **Y** `localStorage` solo tiene claves de `docintel.lang`, `docintel.theme` y `docintel.reviewer`, y `sessionStorage`,
  `indexedDB` y las cookies están vacíos

### Requirement: Pantallas estrechas
Todas las pantallas DEBEN (MUST) poder usarse desde 360 px de ancho, sin desplazamiento horizontal de la página.

#### Scenario: Teléfono de 360 px
- **DADO** (GIVEN) la web real en una ventana de 360 × 640
- **CUANDO** (WHEN) se abren la subida, un procesado, la lista y el detalle de una factura
- **ENTONCES** (THEN) en ninguna el ancho del documento supera 360 px, y los botones principales miden 44 px de alto o más

### Requirement: Servidor de desarrollo
`npm run dev` DEBE (MUST) servir la web solo en `127.0.0.1` y enviar `/api` al backend, por defecto `http://127.0.0.1:8080`. La
variable `DOCINTEL_API` DEBE permitir cambiar ese destino.

#### Scenario: Destino del proxy
- **DADO** (GIVEN) la configuración de Vite
- **CUANDO** (WHEN) se carga sin `DOCINTEL_API` y con `DOCINTEL_API=http://127.0.0.1:18080`
- **ENTONCES** (THEN) `server.host` es `"127.0.0.1"`, y el destino de `/api` es `"http://127.0.0.1:8080"` y
  `"http://127.0.0.1:18080"`, respectivamente
