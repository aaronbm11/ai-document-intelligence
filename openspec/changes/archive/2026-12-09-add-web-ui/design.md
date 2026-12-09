# Diseño: add-web-ui

## Contexto

La API ya ofrece todo lo necesario: subida con eventos SSE, lista, detalle, PDF original y revisión con bloqueo optimista.
Este cambio añade el cliente web y la forma de servirlo.

El usuario no verá esta spec antes de la implementación, así que las dudas están resueltas aquí (decisión 14).

Lo marcado como **comprobado** se ha probado con las versiones de la decisión 1, en contenedores propios, sin LLM y sin tocar
la demo.

## Decisión 1: dependencias

Versiones del registro de npm a 2026-12-08, sin conflictos de `peerDependencies` ni avisos de `npm audit` (**comprobado**). Se
fijan exactas en `package.json` y en `package-lock.json`.

| Uso | Paquete y versión | Por qué |
|---|---|---|
| Interfaz | `react` y `react-dom` 19.3.1 | Decisión del proyecto |
| Enrutado | `react-router` 8.5.3 | Rutas, filtros en la URL y `useBlocker`, que avisa antes de perder un borrador |
| Datos | `@tanstack/react-query` 5.108.7 | Caché, estados de carga y recarga. A mano sería más código y más fallos |
| Validación | `zod` 4.6.7 | Un solo esquema da el tipo de TypeScript y la comprobación en ejecución |
| PDF | `pdfjs-dist` 6.5.438 | Es lo que permite subrayar la cita; el visor del navegador no lo permite. Sin `react-pdf`, que solo envuelve |
| Componentes | `@base-ui/react` 1.9.0 | Base accesible de shadcn/ui (decisión 2) |
| Estilos de shadcn/ui | `class-variance-authority` 0.7.1 y `cn` 0.5.2 | Los importan sus componentes. `cn` es de los autores de shadcn/ui y sustituye a `clsx` y `tailwind-merge` |
| Iconos | `lucide-react` 1.89.0 | Iconos de shadcn/ui, incluidos en el paquete |
| Letra | `@fontsource-variable/archivo` y `@fontsource-variable/spline-sans-mono` 5.3.1 | Fuentes autoalojadas, licencia OFL |
| Construcción | `vite` 8.4.2, `@vitejs/plugin-react` 6.3.1, `typescript` 7.0.2, `tailwindcss` y `@tailwindcss/vite` 4.3.5 | Estándar con React |
| Tipos | `@types/react` 19.3.3, `@types/react-dom` 19.3.0, `@types/node` 26.6.11 | |
| Reglas de estilo | `oxlint` 1.97.0, con los complementos de React y accesibilidad | `typescript-eslint` aún no admite TypeScript 7 |
| Tests | `vitest` 5.1.2, `jsdom` 31.0.1, `@testing-library/react` 16.3.3, `/dom` 10.4.2, `/user-event` 14.6.14 y `/jest-dom` 8.0.0 | |
| Extremo a extremo | `@playwright/test` 1.65.2 y `@axe-core/playwright` 4.14.1 | |

**Lo que no se añade:**

- **i18n:** dos tablas TypeScript y una función `t` de pocas líneas con `Intl.PluralRules`. El tipo de la segunda tabla sale de
  la primera, así que una clave que falte no compila.
- **Animación:** CSS.
- **Formularios y estado global:** `useReducer` y contexto.
- **API simulada:** un `fetch` falso propio. **Comprobado:** MSW 3 falla al enviar un `FormData` de jsdom.
- **`tw-animate-css`:** las clases `animate-in` y `animate-out` que traen los componentes copiados se sustituyen por
  transiciones propias.

Los componentes de shadcn/ui se copian con `npx shadcn@4.24.1 add` y el estilo `base-nova`, y pasan a ser código del proyecto.
El CLI no queda como dependencia.

## Decisión 2: shadcn/ui sobre Base UI, para una CSP estricta

shadcn/ui ofrece los mismos componentes sobre Radix o sobre Base UI. Los diálogos de Radix bloquean el desplazamiento con una
etiqueta `<style>`, y eso obliga a permitir `style-src 'unsafe-inline'`.

Con Base UI basta `style-src 'self'`. **Comprobado** en Chromium y Firefox, con diálogos, pestañas y pdf.js: ningún aviso de
CSP.

## Decisión 3: organización

```
frontend/
  contract/        respuestas reales, generadas por el backend (decisión 4)
  e2e/             pruebas con navegador, LLM falso y su Compose
  public/boot.js   pone el tema y el idioma antes de pintar
  src/
    api/           esquemas zod, cliente HTTP y lector SSE
    app/           rutas, cabecera, idioma y tema
    components/ui/ componentes de shadcn/ui
    features/      documents, upload y review
    i18n/          es.ts, en.ts y t
    lib/           formatos de números y fechas
    pdf/           pdf.js, visor y búsqueda de la cita
```

La lógica (lector SSE, formatos, borrador, reubicación de líneas, búsqueda de la cita) son funciones puras con tests propios,
sin React.

**Rutas:** `/` (subida), `/documents` (lista) y `/documents/:id` (detalle). pdf.js se carga solo cuando hace falta.

## Decisión 4: contrato con la API

| Opción | A favor | En contra |
|---|---|---|
| **Respuestas reales en ficheros** | Usa los tests del backend. Sirven como datos de prueba del frontend | Hay que regenerarlas al cambiar la API |
| OpenAPI y generador de tipos | Estándar | Otra dependencia en producción. Los tipos salen de anotaciones, no de respuestas reales |
| Tipos a mano | Nada que montar | Se separan sin que nadie lo note |

`ApiContractFilesTest`, en el backend, genera las respuestas con `PipelineFakes` y las compara con `frontend/contract/`. Si
difieren, falla. Para regenerarlas: `./mvnw test -Dtest=ApiContractFilesTest -Dcontract.update=true`. Los ids, los tamaños y
las duraciones se sustituyen por valores fijos.

| Fichero | Contenido |
|---|---|
| `invoice-valid.json` | «La factura completa» |
| `invoice-doubtful.json` | «La factura dudosa»: `total` 180.00 y `TOTAL_INCOHERENTE` |
| `invoice-issues.json` | La dudosa, con `issueDate` `"31/02/2026"` y la cita de `number` fuera de la página |
| `invoice-reviewed.json` | La dudosa, tras `SET` `total` `"181.50"`, `REMOVE` `lines[0]` y `ADD` `lines` en una acción, y aprobada con motivo |
| `delivery-note.json` | El albarán |
| `unsupported.json`, `ambiguous.json`, `no-text.json` | Documentos sin extracción |
| `list.json` | Lista con los cuatro estados de revisión |
| `problem-<slug>.json` | `llm-timeout`, `llm-not-configured`, `file-too-large`, `invalid-review`, `version-conflict`, `review-closed` y `document-not-found` |
| `stream-<caso>.txt` | Flujos `invoice`, `duplicate`, `ocr-unsupported` y `timeout` |
| `catalog.json` | Valores de los enumerados, campos de cada tipo con su tipo Java, y tamaño y páginas máximos |

En el frontend, cada fichero se valida con su esquema y el resultado tiene que ser igual al original. zod descarta las claves
que no conoce, así que un campo nuevo en el backend también hace fallar el test.

En ejecución se ignoran las claves desconocidas, pero una respuesta sin un campo necesario da un error claro, no una pantalla
a medias.

## Decisión 5: lector SSE

`EventSource` solo hace `GET`, así que se lee el cuerpo de `fetch`:

1. `TextDecoder` con `stream: true`, para los caracteres UTF-8 cortados.
2. Un analizador que acumula texto y entrega un evento en cada línea en blanco. Admite `\n`, `\r\n` y `\r`, varias líneas
   `data:` y comentarios.
3. Los datos se validan con zod. Un evento o un paso desconocido, o un paso con datos no válidos, se ignora.
   - Un `document` fuera del contrato significa que el documento está guardado: se dice y se enlaza la lista, sin ofrecer reenviarlo.
   - Un `error` fuera del contrato muestra el texto de respuesta inesperada, sin reintentar.
4. Si el flujo acaba sin `document` ni `error`, el resultado es «conexión cortada».

**Un clic, una petición.** El `fetch` sale del manejador del clic, nunca de un efecto, con una marca síncrona en una `ref` que se pone
antes de enviar. Así ni un doble clic ni `StrictMode`, que repite los efectos, pagan dos veces.

Los pasos se muestran al llegar. No hay cola ni duración mínima: si un paso dura 5 ms, su línea aparece ya terminada.

La subida vive en un contexto por encima de las rutas. Cambiar de pantalla no corta el `fetch`, y la cabecera muestra un
indicador con el paso actual.

## Decisión 6: números y fechas

**Nunca se usa `number` para un importe.** El valor canónico es una cadena de principio a fin. `Intl.NumberFormat` formatea
cadenas decimales sin perder cifras (**comprobado** con `"999999999999999.123456"`).

**Mostrar:** con separador de miles siempre y la escala que tenga el valor, con 2 decimales como mínimo en los importes. El
símbolo sale solo del campo `currency`; si falta, no se supone euros.

**Escribir números.** `D` es el separador decimal del idioma de la interfaz (`,` en castellano, `.` en inglés) y `O`, el otro. Se
quitan los espacios exteriores y el signo inicial (`-` o `−`), y se aplica la primera regla que encaje:

| # | Forma | Lectura | En castellano | En inglés |
|---|---|---|---|---|
| 1 | `\d+(D\d+)?` | Decimal | `181,5` → `181.5` | `1.234` → `1.234` |
| 2 | `[1-9]\d{0,2}(O\d{3})+D\d+` o `[1-9]\d{0,2}(O\d{3}){2,}` | `O` separa miles | `1.234,50` → `1234.50` | `1,234,567` → `1234567` |
| 3 | `[1-9]\d{0,2}(␠\d{3})+(D\d+)?`, con `␠` espacio, U+00A0 o U+202F | El espacio separa miles | `1 234,50` → `1234.50` | `1 234.50` → `1234.50` |
| 4 | `[1-9]\d{0,2}O\d{3}` | **Ambiguo: error** | `1.234`, `-1.234` | `1,234` |
| 5 | `\d+O\d+` | Decimal. Es lo que escribe el teclado numérico | `181.50`, `0.125`, `1234.567` | `181,50` → `181.50` |
| 6 | `[1-9]\d{0,2}(D\d{3})+O\d+` o `[1-9]\d{0,2}(D\d{3}){2,}` | `D` separa miles: no hay otra lectura | `1,234.50` → `1234.50` | `1.234,50` → `1234.50` |
| 7 | Cualquier otra | Error de formato | `,5`, `5,`, `1,2,3`, `1e3`, `12 €` | `.5`, `5.` |

Después se quitan los ceros a la izquierda (`0150` → `150`) y el signo de un cero (`-0,00` → `0.00`, como hace el backend). Más de 15
cifras enteras o de 6 decimales es un error. `packageCount` solo admite de 1 a 9 cifras, sin separadores.

Debajo del campo se ve siempre cómo se ha entendido: «Se guardará 1.234,50». El error de un número ambiguo propone las dos formas,
con su signo.

**Escribir fechas:** `<input type="date">`. El navegador la muestra en su formato y siempre entrega `AAAA-MM-DD`, o `""` si
está vacía o a medias (`validity.badInput`). Se muestran
con el mes en letra («27 nov 2026», «Nov 27, 2026»), que no se confunde. Las fechas sin hora se formatean en UTC, para que la
zona horaria no cambie el día.

**Un control en blanco nunca significa `null`.** Solo lo envían «Dejar vacío» y, en la firma de recepción, «No consta»:

| Campo | Control en blanco | Fecha a medias |
|---|---|---|
| Con valor | Error: «Escribe un valor o pulsa «Dejar vacío»» | Error: «La fecha está incompleta» |
| Ausente, o de una entrada nueva | Sin cambio | Error: «La fecha está incompleta» |

«Dejar vacío» aparece en los campos con valor o con formato no reconocido. Al pulsarlo, el control se sustituye por «Se dejará vacío» y
«Deshacer».

**Firma con formato no reconocido.** Mientras no se edite, no hay ninguna opción marcada: ni «Sí» ni «No consta» describen lo que hay. Así,
elegir «No consta» es un cambio y envía `null`.

**Textos extraídos con caracteres que la API no admite.** El backend guarda el texto del LLM tal cual, pero en una corrección rechaza las
categorías Unicode `Cc`, `Cf`, `Cs`, `Zl` y `Zp`. Además, `<input type="text">` borra los saltos de línea sin dejar un espacio. Por eso, al
abrir el control de un campo de texto y al pulsar «Confirmar valor», el valor del documento se convierte así, en orden:

1. Se quitan los caracteres invisibles (`Cf`, como el guion opcional, y `Cs`).
2. Cada grupo de saltos de línea, tabuladores y demás caracteres de control (`Cc`, `Zl` y `Zp`), con los espacios de alrededor (también U+00A0
   y U+202F), pasa a ser un solo espacio.
3. Se quitan los espacios exteriores.

Los demás espacios no cambian. El control contiene el texto convertido, y al confirmar se ve «Se guardará …» si difiere del original. Abrir
el control, o volver a dejar ese texto, no es un cambio. Si el resultado está en blanco o pasa de 500 caracteres, confirmar da el mismo error
que escribirlo. Lo que escribe la persona no se convierte: un carácter no admitido sigue siendo un error.

**Mensajes de los hallazgos.** La API escribe las cifras en formato canónico («El total (180.00) no coincide…»). En los 5
códigos cuyos argumentos son cifras o fechas (`SUMA_LINEAS_INCOHERENTE`, `TOTAL_INCOHERENTE`, `CUOTA_IVA_INCOHERENTE`,
`VENCIMIENTO_ANTERIOR_A_EMISION` y `CANTIDAD_NO_POSITIVA`), el frontend cambia `-?\d+\.\d+` y `\d{4}-\d{2}-\d{2}` por su
formato local. Los demás se muestran tal cual, porque pueden citar texto del documento.

## Decisión 7: borrador de correcciones

El borrador no guarda operaciones, sino el resultado que quiere la persona: valores por campo, entradas borradas y entradas
nuevas, cada entrada con una clave estable. Las operaciones se calculan al guardar, en este orden:

1. `SET` de los campos y de las entradas existentes, con sus índices actuales y en el orden de los campos.
2. `REMOVE`, de mayor a menor índice.
3. Por cada entrada nueva, `ADD` y los `SET` de sus campos, con el índice que tendrá.

Así ningún cambio depende de un índice que otro haya movido. Cada operación recuerda su campo, para llevar `changes[i]` de un
422 a su sitio.

- Dejar un campo con su valor actual quita el cambio. La excepción es **«Confirmar valor»** en un campo sin respaldo: envía el
  mismo valor, que es como la API registra que una persona lo da por bueno.
- **«Dejar vacío»** envía `null`. Un control en blanco, no (decisión 6).
- **Editar una entrada y borrarla después:** solo cuenta y se envía el borrado. Al deshacerlo, vuelven sus cambios.
- **El contador** suma un cambio por campo de lo que ya existía, por entrada borrada y por entrada nueva. El límite de 100 se aplica a las
  operaciones.
- Un valor con error cuenta como cambio e impide guardar.

**Respuesta perdida.** Si un envío acaba sin respuesta de la API (error de red, cuerpo que no es Problem Details, 200 fuera del
contrato) o con un 500, puede haberse guardado. La web recuerda esa petición: ruta, versión, nombre y contenido. La recuerda hasta que
el documento pase de esa versión, porque puede llegar al servidor más tarde. Si se pierden varias con la misma versión, recuerda todas.

**Al recibir una versión nueva**, por «Comprobar», por un 409 (`version-conflict` o `review-closed`) o por otra carga, se hace siempre lo
mismo y en este orden:

1. **¿Es propia?** Se busca en `history` la acción `version + 1` y se compara con las peticiones recordadas. Es propia si coinciden el tipo,
   el nombre y, en una corrección, `op`, `path` y `newValue` de cada cambio, en orden; en una aprobación o un rechazo, el motivo (`null` si
   iba en blanco). Los textos se comparan como se enviaron, sin espacios exteriores.
2. **Si lo es**, se quita del borrador lo enviado, incluidos sus `ADD` y `REMOVE`, y no cuenta como conflicto. Si la persona siguió
   editando, sus cambios posteriores se conservan: una entrada nueva que ya se guardó pasa a ser esa entrada real. Lo que
   deshizo después queda como se guardó, con el aviso «Tu corrección anterior sí se guardó». Si deshizo el borrado de una línea y la editó,
   esos cambios se apartan con «Esta línea ya no existe».
3. **Las demás acciones** posteriores a la versión del borrador son de otra persona: se recoloca lo que quede, como se explica abajo. El
   aviso de conflicto solo sale si queda algo en el borrador; si no, basta con mostrar el documento actual.
4. Las peticiones recordadas se olvidan, porque esa versión ya está ocupada.

Así, una corrección propia nunca se duplica ni aparece como ajena. Si dos personas con el mismo nombre envían exactamente lo mismo, el
resultado también es el que ambas querían.

**Conflicto con otra persona.** No se reenvía nada solo:

1. Se descarga el documento actual y se aplica la comprobación anterior.
2. Su `history` dice qué cambió desde la versión del borrador. Se reproducen los `ADD` y `REMOVE` para saber dónde está ahora
   cada línea.
3. El borrador se recoloca. Un cambio sobre una línea que ya no existe se aparta y se enseña, para poder copiarlo.
4. Un aviso explica qué ha pasado y cada campo que cambió la otra persona lo indica: «Ahora vale 200,00».
5. Un `SET` que ya coincide con un valor corregido se quita.

La misma reproducción del historial relaciona cada línea corregida con su original.

**Aprobar y rechazar** envían la versión que se veía al abrir el diálogo, no la última recibida. Si llega otra más nueva con el diálogo
abierto, o la API responde 409 por una acción ajena, se cierra, se avisa con el texto de «Versión nueva»
y el motivo se conserva. Al perderse la respuesta, el diálogo muestra «No se sabe si se ha guardado» y «Comprobar»: si la acción era propia, el documento aparece cerrado, sin aviso de conflicto; si la versión no ha cambiado, se puede
confirmar otra vez.

**React Query.** La web habla con `127.0.0.1`, así que no depende de que haya Internet:

| Opción | Consultas | Acciones |
|---|---|---|
| `networkMode` | `'always'`: sin ella, sin Internet quedarían en pausa | `'always'` |
| `retry` | `false`: hay un botón «Reintentar» | `false`: repetir sola podría pisar una revisión |
| `refetchOnWindowFocus` | Lista, `true`, para ver lo que ha terminado; detalle, `false` | |
| `refetchOnReconnect` | Lista, `true`; detalle, `false` | |

Antes de enviar una acción se cancelan las cargas en curso de ese documento, y una respuesta con una versión menor que la mostrada se
descarta. La subida no usa React Query.

**Cambio de idioma con borrador:** los valores válidos se vuelven a escribir en el formato nuevo. Uno no válido conserva su texto y sigue
siendo un error, traducido, hasta que la persona lo edite. No se vuelve a interpretar: `1.234`, ambiguo en castellano, sería 1,234 en
inglés sin que nadie lo hubiera decidido.

## Decisión 8: visor y cita

El visor muestra una página cada vez: un `canvas` y, encima, la capa de texto de pdf.js, que permite seleccionar y localizar
texto. Cada página se dibuja al pedirla, así que 50 páginas no son un problema.

**Valor sin página o sin cita:** no hay adónde ir, así que no hay botón de evidencia. El campo está sin respaldo y dice «La IA no indicó
dónde lo leyó», con la cita o la página que sí haya.

**Localizar la cita:** se juntan los textos de la página, se quitan todos los espacios y se pasan a minúsculas. Se busca la
cita tratada igual y cada carácter encontrado se lleva a su elemento. `Range.getClientRects()` da los rectángulos. Se señalan
todas las apariciones y el visor se desplaza a la primera.

**Comprobado** con `scripts/smoke/factura.pdf` en los dos navegadores. Java usa PDFBox y el navegador pdf.js, así que el orden
del texto puede diferir. Si la cita no aparece, o la página es un escaneo sin texto, el visor va a la página y lo dice, con la
cita al lado. No se hace OCR en el navegador.

**pdf.js sin red externa ni WebAssembly:** `cmaps`, `standard_fonts` y los decodificadores de respaldo se copian a
`public/pdfjs/` antes de construir. Se usa `useWasm: false`. **Comprobado** con una imagen JPEG 2000. No se cargan ni las
anotaciones ni los scripts del PDF.

## Decisión 9: servidor web

`nginx:1.30.8-alpine-slim`, con la web construida en `node:26.14.0-alpine3.25`. Escucha en el 8080 del contenedor como usuario
`nginx`, con los temporales en `/tmp`. Se publica en `127.0.0.1:3000`.

| Asunto | Configuración | Comprobado |
|---|---|---|
| Mismo origen | `location /api/` con `proxy_pass` a `backend:8080`. No hace falta CORS | Sí |
| SSE | `proxy_buffering off`, HTTP/1.1 y sin compresión | Los eventos llegan a los 0,15 s, 0,3 s y 4,2 s |
| Espera | `proxy_read_timeout 1200s`. El silencio más largo es una llamada al LLM con sus 2 reintentos, de 300 s cada uno | |
| Tamaño de subida | `client_max_body_size 0` y `proxy_request_buffering off`: decide el backend, su 413 llega como Problem Details y nginx no escribe el PDF en disco | Sí |
| Otros nombres de host | Solo responde a `127.0.0.1` y `localhost`, con cualquier puerto; a los demás, 403 | Sí |
| Envíos desde otra web | Un `POST` con `Sec-Fetch-Site: cross-site` da 403. Sin la cabecera, como `curl`, pasa | Sí |
| Backend recreado | `resolver 127.0.0.11 valid=5s` y destino en una variable. Con un nombre fijo, nginx recordaría la IP antigua y daría 502 | Sí |
| Backend parado | `resolver_timeout` y `proxy_connect_timeout` de 3 s. El 502 es HTML y la web muestra su propio texto | Sí |
| Cliente que se va | nginx cierra la conexión, y el backend termina y guarda | Sí |
| Rutas de la web | `try_files` a `index.html`. Bajo `/assets/` y `/pdfjs/`, un fichero que falta da 404 | |
| Caché | `/assets/`, con un resumen del contenido en el nombre, un año e `immutable`; lo demás (`index.html`, `boot.js` y `/pdfjs/`), `no-cache` | |

**Cabeceras** en todo lo que no es `/api/`:

```
Content-Security-Policy: default-src 'none'; script-src 'self'; worker-src 'self'; style-src 'self'; font-src 'self';
  img-src 'self' data: blob:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'
X-Content-Type-Options: nosniff
Referrer-Policy: no-referrer
Cross-Origin-Opener-Policy: same-origin
Permissions-Policy: camera=(), microphone=(), geolocation=()
```

En nginx, un `add_header` dentro de un `location` anula los del nivel superior, así que van en un fichero incluido en cada
uno. Las respuestas de `/api/` conservan las cabeceras del backend.

## Decisión 10: pruebas de extremo a extremo

| Opción | A favor | En contra |
|---|---|---|
| **Compose con las imágenes de producción y un Anthropic falso** | Prueba también nginx, la CSP, el SSE a través del proxy y Tesseract. Sin código de prueba en producción | Necesita Docker |
| `spring-boot:test-run` con clases falsas | Arranca antes | No prueba nginx ni la imagen, y Tesseract no está en el sistema |

La URL del proveedor ya es configurable (`docintel.extraction.claude.base-url`). `frontend/e2e/compose.e2e.yaml` la dirige a un
servidor Node de un fichero, que elige la respuesta según el texto del documento, con las fixtures de
`backend/src/test/resources/fixtures/raw`, y tarda 1,5 s por llamada.

**Redes.** Un contenedor que solo está en una red `internal` no publica puertos. Por eso `web` está en dos: la `default`, que es interna, y
`puerta`, por la que se publica. `backend`, `postgres` y el LLM falso están solo en la interna (**comprobado**).

**Cuatro barreras contra el gasto:** clave falsa escrita en el Compose, URL del servidor falso, red sin salida a Internet y una
comprobación de las tres antes de enviar nada. Esta última pide, desde el contenedor `backend` y con la URL de su propia configuración,
`/identidad`, que en el servidor falso responde `docintel-llm-falso`.

`scripts/e2e.sh` usa el proyecto `docintel-e2e`, el puerto `127.0.0.1:28081` y su propio fichero de entorno, y lo borra todo al
terminar. Los argumentos se pasan a Playwright.

**Los PDF de prueba** los crea Chromium a partir de HTML, con `page.pdf()`. Parecen facturas de verdad, sirven para las
capturas y cada ejecución genera ficheros nuevos, que no son duplicados. **Comprobado** que el backend lee bien su texto. Una
página escaneada es una captura metida como imagen.

**Navegadores:** `npx playwright install chromium firefox` funciona en esta máquina sin permisos de administrador
(**comprobado** en Ubuntu 26.04). Chromium ejecuta todo. Firefox, que es el del usuario, el recorrido completo y el visor.

## Decisión 11: dirección visual, «la mesa de revisión»

La interfaz se inspira en lo que hay en una mesa cuando alguien repasa facturas: papel, tinta, tique y **rotulador
fluorescente**. El amarillo del rotulador significa solo una cosa en toda la aplicación: *esto es evidencia del documento*. No
se usa en botones ni en avisos.

**Nada de:** degradados, sombras difusas, cuadrículas de tarjetas iguales, emojis ni ilustraciones de robots.

### Color

Paleta cálida, de papel crema y tinta parda, con la acción en terracota oscura (petición del usuario tras probar la
primera versión, que era verde grisácea).

| Token (variable de shadcn/ui) | Claro | Oscuro | Uso |
|---|---|---|---|
| mesa (`background`) | `#F5EDE3` | `#16100C` | Fondo, crema |
| papel (`card`, `popover`) | `#FFFBF5` | `#201814` | Superficies, marfil |
| hundido (`muted`) | `#ECE1D3` | `#2C221C` | Fila activa, campos desactivados |
| tinta (`foreground`) | `#2B1D16` | `#F4EAE0` | Texto, pardo casi negro |
| suave (`muted-foreground`) | `#664D40` | `#C4AF9F` | Texto secundario |
| línea (`border`) | `#DCCBB9` | `#45362C` | Separadores (decorativos, sin mínimo de contraste) |
| borde (`input`) | `#8A6F5E` | `#9C8473` | Contorno de controles |
| acción (`primary`, `ring`) | `#9A3A16` | `#EF9466` | Botón principal, enlaces y foco. Terracota, tono 16° / 20° |
| sobre acción (`primary-foreground`) | `#FFFFFF` | `#2A0D05` | Texto del botón principal |
| rotulador (`marker`) | `#FFE04A` | `#FFE04A` | Evidencia, con texto `#2B1D16` en los dos temas |
| filo del rotulador (`marker-edge`) | `#8A6A00` | — | Contorno de 1 px de la etiqueta de evidencia, solo en claro |
| bien / fondo (`ok`) | `#3D6420` / `#E6F0D6` | `#A8D483` / `#1E2D13` | Verde oliva, tono 94° |
| duda / fondo (`warn`) | `#7E4E00` / `#FBE7BE` | `#F1BE5E` / `#392805` | Ámbar, tono 37° / 39° |
| mal / fondo (`destructive`) | `#9B1546` / `#F9E0EA` | `#FF92B4` / `#441425` | Carmesí frambuesa, tono 338° / 341° |
| nota / fondo (`info`) | `#2C5A86` / `#E1EAF4` | `#9EC3EE` / `#172A40` | Azul tinta, tono 209° / 212° |

**Contraste comprobado** (fórmula de luminancia relativa de WCAG 2.x). Mínimos: 4,5:1 para texto y 3:1 para contornos
de controles y foco.

| Par | Claro | Oscuro | Mínimo |
|---|---|---|---|
| tinta sobre mesa / papel / hundido | 14,03 / 15,79 / 12,62 | 15,89 / 14,72 / 13,08 | 4,5 |
| suave sobre mesa / papel / hundido | 6,70 / 7,54 / 6,03 | 8,96 / 8,30 / 7,38 | 4,5 |
| sobre acción sobre acción (texto del botón) | 7,02 | 7,86 | 4,5 |
| acción sobre papel (enlaces) | 6,81 | 7,57 | 4,5 |
| acción sobre mesa / hundido (enlaces) | 6,05 / 5,44 | 8,17 / 6,73 | 4,5 |
| borde sobre papel / mesa / hundido | 4,51 / 4,01 / 3,60 | 4,96 / 5,35 / 4,41 | 3 |
| foco (acción) sobre mesa / papel | 6,05 / 6,81 | 8,17 / 7,57 | 3 |
| texto sobre rotulador | 12,41 | 12,41 | 4,5 |
| filo del rotulador sobre papel / mesa / hundido | 4,92 / 4,37 / 3,93 | — | 3 |
| bien sobre su fondo / sobre papel | 5,85 / 6,70 | 8,62 / 10,32 | 4,5 |
| duda sobre su fondo / sobre papel | 5,80 / 6,84 | 8,29 / 10,20 | 4,5 |
| mal sobre su fondo / sobre papel | 6,52 / 7,87 | 7,30 / 8,34 | 4,5 |
| nota sobre su fondo / sobre papel | 5,93 / 6,99 | 7,97 / 9,56 | 4,5 |

El mínimo de toda la tabla es 3,60:1 (borde sobre hundido claro), por encima de 3:1.

**Acción y mal no se confunden.** Su luminancia es casi igual (1,16:1 en claro, 1,10:1 en oscuro), así que no se
distinguen por claridad sino por cuatro vías a la vez:

1. **Tono:** la acción es terracota anaranjada (16° / 20°) y mal es carmesí frambuesa, hacia el rosa (338° / 341°); hay
   unos 38° de diferencia en la rueda, en lados opuestos del rojo puro.
2. **Forma:** la acción es el único botón **relleno**. Lo destructivo (el botón «Rechazar» y su confirmación) nunca se
   rellena: texto y contorno de 1 px en color mal sobre papel, como los botones secundarios.
3. **Icono:** lo destructivo lleva siempre su icono (`Ban` en «Rechazar» y en el estado `REJECTED`); la acción, el suyo
   o ninguno, nunca `Ban`.
4. **Texto:** el verbo dice lo que pasa («Rechazar», «Aprobar»), y el estado `REJECTED` aparece con su fondo propio de mal,
   que la acción no usa nunca.

Bien, duda y nota se han calentado un poco (oliva, ámbar y azul tinta), pero quedan lejos de la acción y entre sí: oliva
94°, ámbar 37°, azul 209°. La duda es la más cercana a la acción (unos 20°), y se separa por ir siempre sobre su fondo
ámbar claro con `TriangleAlert`, nunca como botón.

**El rotulador sobre crema.** `#FFE04A` sobre la mesa crema queda a 1,13:1 y sobre el papel marfil a 1,27:1: el amarillo se
distingue por saturación, pero la luminancia apenas cambia. Se mantiene el color, porque es el que se pide para la evidencia
y sobre la página del PDF, que es blanca, se ve igual que antes. Para que la etiqueta «pág. N» no dependa de ese matiz, en
claro lleva un filo de 1 px en `#8A6A00` (el mismo amarillo, oscurecido; 4,92:1 sobre papel), además de su icono
`Highlighter` y su texto. En oscuro no hace falta: el rotulador destaca a 13,32:1 sobre el papel. El filo no es un color
nuevo para otra cosa: solo aparece alrededor del rotulador.

La página del PDF es siempre blanca, también en oscuro. El subrayado usa `mix-blend-mode: multiply`. La selección de texto sobre el PDF
usa la acción clara al 30 %, y el fondo tras un diálogo, `#16100C` al 60 % en los dos temas. El favicon pasa a la acción clara.

### Letra y medidas

- **Archivo** (variable en grosor y anchura) para todo el texto. Títulos con anchura 112 % y grosor 650; etiquetas de los
  campos con anchura 88 % y grosor 550, como los rótulos de un impreso. Cifras con `tabular-nums`.
- **Spline Sans Mono** para lo literal: citas, modelos, NIF y el tique.
- Tamaños: 13, 15 (base), 18, 24 y 34 px. Interlineado 1,45 en texto y 1,15 en títulos.
- Espaciado en múltiplos de 4 px. Filas de datos de 44 px como mínimo.
- Radios: 2 px en papel y tique, 6 px en controles. Una sola sombra, corta y sin difuminar: `0 1px 0` del color línea.
- Foco: contorno de 2 px en color acción (terracota), separado 2 px. Nunca en color mal.

### Estados, siempre con icono y texto

| Estado | Icono (lucide) | Color | es / en |
|---|---|---|---|
| `VALID` | `Check` | bien | Datos coherentes / Data checks out |
| `NEEDS_REVIEW` | `TriangleAlert` | duda | Necesita revisión / Needs review |
| `UNSUPPORTED` | `FileX` | suave | No soportado / Unsupported |
| `NOT_REQUIRED` | `Minus` | suave | Revisión opcional / Review optional |
| `PENDING` | `Clock` | duda | Pendiente / Pending |
| `APPROVED` | `Stamp` | bien | Aprobado / Approved |
| `REJECTED` | `Ban` | mal | Rechazado / Rejected |

| Evidencia de un campo | Icono | Aspecto además del color | es / en |
|---|---|---|---|
| Con respaldo | `Highlighter` | Etiqueta «pág. 1» con fondo de rotulador y, en claro, filo de 1 px | pág. N / p. N |
| Sin respaldo | `Unlink` | Subrayado discontinuo bajo el valor. Sin página o sin cita, además, «La IA no indicó dónde lo leyó» | Sin respaldo / Unsupported by the page |
| Corregido | `PencilLine` | Barra vertical continua a la izquierda | Corregido a mano / Corrected by hand |
| Vaciado a mano | `Eraser` | Barra vertical continua y raya «—» | Vaciado a mano / Cleared by hand |
| Ausente | `CircleDashed` | Valor en cursiva, sin barra | No consta / Not stated |
| Formato no reconocido | `FileWarning` | Texto original entre comillas | Formato no reconocido / Unrecognised format |
| Sin guardar | `Circle` relleno | Barra vertical discontinua | Sin guardar / Unsaved |

## Decisión 12: secuencia del procesado

A la izquierda, **la hoja**: las páginas reales del PDF, dibujadas en el navegador desde el fichero elegido. A la derecha, **el
tique**: empieza en blanco e imprime una línea con cada evento. No hay una lista de pasos futuros, porque no se sabe cuáles
habrá.

| Momento | La hoja | El tique |
|---|---|---|
| **0. Enviando** (petición en curso, sin eventos) | Entra desde abajo 24 px y se posa (320 ms) | Sale de la ranura con el nombre, el tamaño y «Enviando el PDF» |
| **1. `PDF_READING`** | Una línea de luz de 2 px en color acción (terracota) baja por la hoja, 1,8 s por pasada, en bucle | Se imprime «Leyendo el PDF»: la línea aparece de arriba abajo (180 ms) |
| **2. `OCR`** | La hoja pasa a la página del evento, con un giro de 200 ms. Una trama de puntos la recorre por bandas, 2,4 s por pasada | «Reconociendo texto · página 2 de 3». Con varias páginas, se actualiza la misma línea |
| **3. `CLASSIFICATION`** | Vuelve a la página 1. Dos esquinas de encuadre se abren y cierran 4 px, 1,6 s por ciclo | «Decidiendo qué documento es» y el modelo en monoespaciada, con un cursor que parpadea |
| **4. `EXTRACTION`** | Cae el sello con el tipo real, FACTURA o ALBARÁN: escala 1,25 → 1 y giro de −4°, en 220 ms. Después, una franja de rotulador al 35 % cruza la hoja de izquierda a derecha, 2,2 s por pasada. No se para en ningún texto, porque aún no hay citas | «Extrayendo los datos», con el tipo y el modelo |
| **5. `VALIDATION`** | La franja desaparece (150 ms) | «Comprobando sumas, fechas y citas» |
| **6. `document`** | Se subrayan las citas **reales** de la página 1, una cada 40 ms, 800 ms como máximo en total | Resultado, tiempo total, tokens y coste reales. El tique se corta: borde dentado y 6 px de caída (240 ms). Aparece «Revisar documento» |
| **Duplicado** | Sin bucles: la hoja se posa y se subrayan sus citas | «Ya estaba guardado. No se ha vuelto a usar la IA». Los tokens y el coste van bajo «Procesado original», nunca como un gasto nuevo |
| **`error`** | El bucle se para y la hoja queda al 60 % de opacidad | La línea en curso se marca con una cruz. Debajo, título, detalle y la acción posible |
| **Corte** | El bucle se para | La línea en curso pasa a discontinua: «Se ha perdido la conexión» |

- **Colores de la secuencia.** La hoja es siempre blanca, así que lo que se dibuja sobre ella usa los valores claros en los
  dos temas: la línea de luz va en la acción clara `#9A3A16` (7,02:1 sobre blanco; la acción oscura quedaría a 2,31:1), y
  la franja y los subrayados, en rotulador `#FFE04A` con `multiply`. El sello va en acción clara, con contorno de 3 px sobre
  blanco: es el tipo del documento, no un error, y nunca usa el color mal. El tique es papel con texto en tinta y suave;
  la cruz de la línea con error y el título del error van en mal, con su icono y su texto.
- Cada línea terminada lleva una marca y su duración real. La línea en curso lleva un contador de segundos.
- Al terminar no se cambia de pantalla sola: el foco va al título del resultado.
- Si pdf.js no puede abrir el fichero (cifrado o dañado), la hoja es una silueta en blanco y el envío sigue.
- **Con `prefers-reduced-motion`** no hay bucles ni desplazamientos. La línea en curso se reconoce por el texto «En curso» y el
  contador. Los cambios son inmediatos.
- Los bucles solo animan `transform` y `opacity`.

## Decisión 13: pantallas

**Cabecera:** nombre, «Subir», «Documentos», indicador de la subida en curso, idioma y tema (sistema, claro, oscuro).

**Subida, escritorio.** En móvil, las mismas piezas en una columna y la zona de soltar es un botón ancho.

```
┌ Document Intelligence   Subir  Documentos              ES|EN  ◐ ┐
│                                                                 │
│  Sube una factura o un albarán                                  │
│  ┌───────────────────────────────┐   Qué va a pasar             │
│  │                               │   Se lee el PDF, la IA       │
│  │  Arrastra aquí un PDF         │   extrae los datos y Java    │
│  │  [ Elegir fichero ]           │   comprueba cada uno.        │
│  │  Hasta 10 MB y 50 páginas     │                              │
│  └───────────────────────────────┘   Coste                      │
│   tras elegir:                       Un documento nuevo usa la  │
│   [hoja] factura.pdf · 18 KB         API de Claude y cuesta     │
│   [ Procesar documento ]  Cambiar    dinero. Repetido, no.      │
└─────────────────────────────────────────────────────────────────┘
```

**Procesado.** A la izquierda, escritorio; a la derecha, móvil, con la hoja recortada arriba y el tique debajo.

```
┌──────────────────────────────────────────────┐  ┌───────────────┐
│  Procesando factura.pdf            00:07     │  │ factura.pdf   │
│  ┌──────────────┐    ╔ ranura ═════════════╗ │  │ 00:07         │
│  │ FACTURA ⟋    │    │ factura.pdf   18 KB │ │  │ ┌───────────┐ │
│  │ ~~~~~~~~~~~  │    │ ------------------- │ │  │ │ hoja      │ │
│  │ ~~~~~~       │    │ ✓ Leyendo el PDF    │ │  │ └───────────┘ │
│  │ ▒▒▒▒▒▒ ➝     │    │               0,1 s │ │  │ ✓ Leyendo  0,1│
│  │ ~~~~~~~~~~   │    │ ✓ Decidiendo qué    │ │  │ ✓ Decidiendo  │
│  │ ~~~~~        │    │   documento es      │ │  │   haiku    1,6│
│  │              │    │   claude-haiku-5-5  │ │  │ ▌Extrayendo   │
│  └──────────────┘    │               1,6 s │ │  │   opus     5 s│
│  Puedes salir: el    │ ▌Extrayendo  · 5 s  │ │  │ Puedes salir… │
│  procesado sigue.    │   claude-opus-5-5   │ │  │               │
│                      └─────────────────────┘ │  └───────────────┘
└──────────────────────────────────────────────┘
```

**Lista.** Tabla en escritorio; en móvil, una ficha por documento.

```
┌───────────────────────────────────────────────────────────────────┐
│ Documentos                                          12 documentos │
│ [Todos] [Pendientes] [Opcional] [Aprobados] [Rechazados]          │
│ Fichero       Tipo     Datos          Revisión    Modelos   Fecha │
│ factura.pdf   Factura  ⚠ Necesita rev. ◷ Pendiente haiku…   8 dic │
│  1 pág.                                            opus…    10:00 │
│ blanco.pdf    —        ⚠ Necesita rev. ⊘ Rechazado Sin IA   8 dic │
│                                      ‹ Anterior   1 de 2  Siguiente ›
└───────────────────────────────────────────────────────────────────┘
móvil:
┌───────────────────────┐
│ factura.pdf           │
│ Factura · 1 pág.      │
│ ⚠ Necesita revisión   │
│ ◷ Pendiente           │
│ haiku… · opus…        │
│ 8 dic 2026, 10:00     │
└───────────────────────┘
```

**Detalle.** Dos columnas desde 1024 px (PDF 55 %, datos 45 %), cada una con su desplazamiento.

```
┌──────────────────────────────────────────────────────────────────────┐
│ ‹ Documentos   factura.pdf   Factura  ⚠ Necesita revisión  ◷ Pendiente│
│ ┌ ‹ 1 de 1 ›  − ajustar +  Abrir ┐ ┌ 1 incidencia ──────────────────┐ │
│ │                                │ │ ⚠ Total: el total (180,00)…  → │ │
│ │  FACTURA Nº F-2026/001         │ ├ Documento ─────────────────────┤ │
│ │  …                             │ │ Número      F-2026/001 ▒pág. 1▒│ │
│ │  Base imponible 150,00         │ │ Serie       No consta          │ │
│ │  ▒TOTAL 181,50▒ €              │ ├ Importes ──────────────────────┤ │
│ │                                │ │┆Total  [181,50  ] ● Sin guardar│ │
│ │                                │ │  «TOTAL 181,50»                │ │
│ │                                │ │  Se guardará 181,50            │ │
│ │                                │ ├ Líneas · 2  ── [+ Añadir línea]┤ │
│ │                                │ │ Historial · Datos de la IA     │ │
│ │                                │ ├ Tu revisión ───────────────────┤ │
│ │                                │ │ Nombre [Ana López] ☐ Recordar  │ │
│ └────────────────────────────────┘ │ [Rechazar]          [Aprobar]  │ │
│                                    └────────────────────────────────┘ │
│ 1 cambio sin guardar                          [Descartar] [Guardar]   │
└──────────────────────────────────────────────────────────────────────┘
móvil: pestañas fijas Datos | PDF. La etiqueta «pág. 1» cambia a PDF, con «Volver al campo»
┌───────────────────────┐
│ ‹ factura.pdf         │
│ [ Datos ]  PDF        │
│ ⚠ 1 incidencia        │
│ Número                │
│ F-2026/001   ▒pág. 1▒ │
│ …                     │
│ Historial · Datos IA  │
│ Tu revisión           │
│ Nombre                │
│ [Ana López          ] │
│ ☐ Recordar mi nombre  │
│ [Rechazar] [Aprobar]  │
├ fija, si hay cambios ─┤
│ 1 cambio sin guardar  │
│ [Descartar] [Guardar] │
└───────────────────────┘
```

**«Tu revisión»** va al final de los datos, con el nombre, «Rechazar» y «Aprobar». El diálogo de confirmación repite el nombre, que es el
mismo dato. La barra con «Descartar» y «Guardar» está fija abajo y solo aparece con cambios. Si al guardar falta el nombre, la página se
desplaza hasta él. «Descartar» pide confirmación.

**Incidencias sin campo propio:** si la ruta es una entrada (`lines[0]`), el mensaje va en la cabecera de esa entrada; si es un grupo o una
lista (`issuer`, `lines`), en la del grupo; si no se reconoce, solo en el resumen.

**Edición:** cada fila tiene un botón «Corregir» que abre el control de ese campo en su sitio. Así, leer no parece un
formulario.

**Grupos de campos:** factura, en «Documento», «Emisor», «Cliente», «Importes», «IVA», «Retención» y «Líneas»; albarán, en
«Documento», «Proveedor», «Cliente», «Entrega», «Importes» y «Líneas».

**Cargas:** siluetas con la forma del contenido y brillo lento, quietas con movimiento reducido.

### Textos que citan los escenarios

| Clave | es | en |
|---|---|---|
| Coste | Un documento nuevo usa la API de Claude y cuesta dinero. | A new document uses the Claude API and costs money. |
| Botón de envío | Procesar documento | Process document |
| No es un PDF | Este fichero no es un PDF. | This file is not a PDF. |
| Grande | El PDF supera los 10 MB. | The PDF is larger than 10 MB. |
| Varios | Sube los PDF de uno en uno. | Upload one PDF at a time. |
| `PDF_READING` | Leyendo el PDF | Reading the PDF |
| `OCR` | Reconociendo texto · página 2 de 3 | Recognising text · page 2 of 3 |
| `CLASSIFICATION` | Decidiendo qué documento es | Working out the document type |
| `EXTRACTION` | Extrayendo los datos | Extracting the data |
| `VALIDATION` | Comprobando sumas, fechas y citas | Checking sums, dates and quotes |
| Salir | Puedes salir: el procesado sigue y el documento aparecerá en la lista. | You can leave: processing continues and the document will appear in the list. |
| Duplicado | Ya estaba guardado. No se ha vuelto a usar la IA. | Already saved. The AI was not used again. |
| Corte | Se ha perdido la conexión | Connection lost |
| Sin servidor | No se puede contactar con el servidor. | The server cannot be reached. |
| Respuesta inesperada | El servidor ha respondido algo que esta página no entiende. | The server sent a response this page does not understand. |
| Ambiguo | Escribe 1234 o 1,234: así no se sabe si el punto separa miles. | Write 1234 or 1.234: it is unclear whether the comma separates thousands. |
| Ambiguo, tras cambiar de idioma | Vuelve a escribirlo: 1234 o 1,234. En el otro idioma no estaba claro. | Type it again: 1234 or 1.234. It was unclear in the other language. |
| En blanco | Escribe un valor o pulsa «Dejar vacío». | Type a value or press “Leave empty”. |
| Fecha a medias | La fecha está incompleta. | The date is incomplete. |
| Sin página o sin cita | La IA no indicó dónde lo leyó. | The AI did not say where it read this. |
| `document` fuera del contrato | El documento se ha guardado, pero esta página no entiende la respuesta. | The document was saved, but this page does not understand the response. |
| Versión nueva con el diálogo abierto | El documento ha cambiado mientras decidías. Compruébalo antes de cerrar la revisión. | The document changed while you were deciding. Check it before closing the review. |
| Conflicto | Otra persona ha revisado este documento. Tus cambios siguen aquí: compruébalos y guarda otra vez. | Someone else reviewed this document. Your changes are still here: check them and save again. |
| Guardado incierto | No se sabe si se ha guardado. | It is unclear whether this was saved. |
| Deshecho tras guardarse | Tu corrección anterior sí se guardó. | Your earlier correction was saved. |
| Cita no localizada | No se puede señalar la cita en esta página. | The quote cannot be highlighted on this page. |
| Definitivo | No se puede deshacer. | This cannot be undone. |
| Nombre | Nadie comprueba este nombre: no es una firma. | Nobody verifies this name: it is not a signature. |

## Decisión 14: dudas resueltas por el usuario

| Duda | Decisión |
|---|---|
| ¿Se procesa nada más elegir el fichero? | No. Hay que pulsar «Procesar documento», porque cuesta dinero |
| ¿Puerto de la web? | 3000. El 8080 sigue siendo la API |
| ¿Se pasa solo al detalle al terminar? | No. El resultado se queda en pantalla, con un botón |
| ¿Se puede aprobar con cambios sin guardar? | No. Primero se guardan o se descartan, para no aprobar algo distinto de lo que se ve |
| ¿Se reenvía solo tras un conflicto? | No. La persona comprueba y guarda |
| ¿Se conserva el borrador al recargar? | No: serían datos de facturas guardados en el navegador. Se avisa antes de salir |
| ¿Se recuerda el nombre? | Mientras la página está abierta. En el navegador, solo si se marca la casilla |
| ¿Idioma inicial? | El del navegador si es es o en; si no, castellano |
| ¿Las rutas se traducen? | No. Un enlace vale en los dos idiomas |
| ¿Error de subida al cambiar de idioma? | Se queda en el idioma en que se pidió. El resto sí cambia |

## Riesgos

- **Es un cambio grande.** `tasks.md` lo divide en 6 bloques, y la aplicación funciona al final de cada uno.
- **Una página maliciosa abierta en el mismo navegador** podría enviar PDF a `127.0.0.1`, que cuestan dinero, y, si hace que su dominio
  apunte a `127.0.0.1`, también leer facturas. En el puerto 3000 lo impiden las dos comprobaciones de la decisión 9. El 8080 sigue como
  estaba: la API no tiene usuarios y protegerla es otro cambio.
- **Versiones muy recientes** (TypeScript 7, Vite 8, pdf.js 6). Funcionan juntas hoy y el lockfile las fija.
