## MODIFIED Requirements

### Requirement: Puerto propio de la prueba de humo
La prueba de humo DEBE (MUST) arrancar con `-f compose.yaml -f scripts/smoke/compose.smoke.yaml`. El segundo fichero solo
DEBE cambiar los puertos publicados, a `127.0.0.1:18080` el backend y `127.0.0.1:18081` la web, para que se pueda ejecutar con la
demo del usuario en marcha. NO DEBE parar ni modificar la demo.

#### Scenario: Ficheros de la prueba de humo
- **DADO** (GIVEN) `scripts/smoke/compose.smoke.yaml` y `scripts/smoke-compose.sh`
- **CUANDO** (WHEN) los lee un test JUnit
- **ENTONCES** (THEN) `compose.smoke.yaml` solo define `services.backend.ports` y `services.web.ports`, los dos con la etiqueta
  `!override` y un único valor: `"127.0.0.1:18080:8080"` y `"127.0.0.1:18081:8080"`
- **Y** el script no contiene `127.0.0.1:8080`, `127.0.0.1/8080`, `127.0.0.1:3000` ni `127.0.0.1/3000`

#### Scenario: Prueba de humo con la demo en marcha
- **DADO** (GIVEN) los puertos 8080 y 3000 de `127.0.0.1` ocupados por otros procesos, como la demo del usuario
- **CUANDO** (WHEN) se ejecuta la prueba de humo
- **ENTONCES** (THEN) termina con código 0 y los otros procesos siguen escuchando en los puertos 8080 y 3000

## ADDED Requirements

### Requirement: Imagen de la web
`frontend/Dockerfile` DEBE (MUST) ser multietapa: construir la web con una imagen de Node y `npm ci`, y servirla con una de nginx,
las dos con etiqueta fija. DEBE ejecutarse con un usuario no root y no declarar secretos. `frontend/.dockerignore` DEBE excluir
`.env`, `node_modules`, `dist` y `e2e`.

#### Scenario: Contenido del Dockerfile de la web
- **DADO** (GIVEN) `frontend/Dockerfile` y `frontend/.dockerignore`
- **CUANDO** (WHEN) los lee un test JUnit
- **ENTONCES** (THEN) hay 2 instrucciones `FROM`: la primera cumple `^node:\d+\.\d+\.\d+-alpine` y la última,
  `^nginx:\d+\.\d+\.\d+-alpine`
- **Y** hay un `RUN` con `npm ci`, la última instrucción `USER` no es `root` ni `0`, y ninguna línea contiene
  `"ANTHROPIC_API_KEY"`, `"POSTGRES_PASSWORD"` ni `"sk-ant"`
- **Y** `.dockerignore` contiene `.env`, `node_modules`, `dist` y `e2e`, cada uno en su línea, con o sin `/` final

### Requirement: Servicio web en la demo
`compose.yaml` DEBE (MUST) definir el servicio `web`, publicado solo en `127.0.0.1:3000`, que depende de `backend` y no recibe
variables de entorno ni volúmenes. Los servicios `postgres` y `backend`, el volumen y las variables de `.env` NO DEBEN cambiar.

#### Scenario: Definición del servicio web
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se lee el servicio `web` de `compose.yaml`
- **ENTONCES** (THEN) `build` es `"./frontend"`, `ports` es exactamente `["127.0.0.1:3000:8080"]` y `depends_on` contiene
  `backend`
- **Y** no tiene las claves `environment`, `env_file`, `volumes` ni `container_name`

### Requirement: Proxy de la API en el mismo origen
El servicio web DEBE (MUST) enviar `/api/` al backend sin cambiar la ruta, los códigos ni los cuerpos, sin acumular los eventos SSE
y con 1 200 s de espera entre datos. NO DEBE limitar el tamaño de la subida: lo decide el backend y su error llega como Problem
Details. DEBE seguir funcionando si el contenedor del backend se recrea con otra IP.

#### Scenario: Errores del backend a través de la web
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) pide `http://127.0.0.1:18081/api/inexistente` y envía a `http://127.0.0.1:18081/api/documents` dos ficheros que
  empiezan por `%PDF-`, de 10 485 761 bytes y de 31 457 280 bytes
- **ENTONCES** (THEN) la primera respuesta es 404 con `type` `"urn:docintel:problem:not-found"`
- **Y** las otras dos son 413 con `Content-Type` `application/problem+json` y `type` `"urn:docintel:problem:file-too-large"`

#### Scenario: Flujo de eventos a través de la web
- **DADO** (GIVEN) la prueba de humo, con la clave vacía ya comprobada dentro del contenedor
- **CUANDO** (WHEN) envía `scripts/smoke/factura.pdf` a `http://127.0.0.1:18081/api/documents` con `Accept: text/event-stream`
- **ENTONCES** (THEN) el flujo tiene exactamente `step` `PDF_READING`, `step` `CLASSIFICATION` y `error` con `status` `503`
- **Y** la respuesta tiene `Content-Type` `text/event-stream` y no tiene `Content-Encoding`

#### Scenario: Configuración del proxy
- **DADO** (GIVEN) `frontend/nginx.conf`
- **CUANDO** (WHEN) lo lee un test JUnit
- **ENTONCES** (THEN) contiene `proxy_buffering off;`, `proxy_request_buffering off;`, `proxy_read_timeout 1200s;`, `client_max_body_size 0;` y
  `resolver 127.0.0.11`

#### Scenario: Backend recreado con la web en marcha
- **DADO** (GIVEN) la prueba de humo con un documento guardado
- **CUANDO** (WHEN) recrea solo el contenedor `backend` y espera a que responda, sin tocar `web`
- **ENTONCES** (THEN) `GET http://127.0.0.1:18081/api/documents/{id}` responde 200 con el mismo `id` antes de 120 s

### Requirement: Peticiones de otras webs
El servicio web DEBE (MUST) responder solo a los nombres de host `127.0.0.1` y `localhost`, con cualquier puerto, y dar 403 a los demás.
También DEBE dar 403 a un `POST` con `Sec-Fetch-Site: cross-site`. En los dos casos NO DEBE enviar nada al backend.

#### Scenario: Nombre de host ajeno
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) pide `/` y `/api/documents` al puerto 18081 con `Host` `malo.example:18081`, y después con `Host` `localhost:18081` y
  `127.0.0.1:18081`
- **ENTONCES** (THEN) las dos primeras respuestas son 403 y el cuerpo no contiene `"items"`, y las otras cuatro son 200

#### Scenario: Envío desde otra página
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) envía `scripts/smoke/blanco.pdf`, ya guardado, a la API a través de la web con `Sec-Fetch-Site`, por separado,
  `cross-site` y `same-origin`, y sin esa cabecera
- **ENTONCES** (THEN) las respuestas son 403, 200 y 200

### Requirement: Rutas y caché de la web
El servicio web DEBE (MUST) responder con `index.html` a las rutas de la aplicación, también al abrirlas directamente. Un fichero
que falta bajo `/assets/` o `/pdfjs/` DEBE dar 404. Los ficheros de `/assets/` DEBEN llevar una caché de un año, y `index.html`,
`boot.js` y los de `/pdfjs/`, `Cache-Control: no-cache`, para que una versión nueva se vea al recargar.

#### Scenario: Páginas y ficheros
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) pide a la web `/`, `/documents/abc`, el primer fichero de `/assets/` que nombra `index.html`, `/boot.js`, un fichero de
  `/pdfjs/standard_fonts/`, `/assets/no-existe.js` y `/pdfjs/no-existe.js`
- **ENTONCES** (THEN) las dos primeras son 200 con el mismo HTML y `Cache-Control` `no-cache`
- **Y** la de `/assets/` es 200 con `Cache-Control` que contiene `max-age=31536000` e `immutable`
- **Y** `/boot.js` y el fichero de `/pdfjs/` son 200 con `Cache-Control` `no-cache`, y las dos últimas, 404

### Requirement: Cabeceras de seguridad de la web
Toda respuesta de la web que no sea de `/api/` DEBE (MUST) llevar las cabeceras de la decisión 9 del diseño de `add-web-ui`. La CSP
NO DEBE permitir `unsafe-inline`, `unsafe-eval`, `wasm-unsafe-eval` ni otros orígenes.

#### Scenario: Cabeceras de cada tipo de respuesta
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) pide a la web `/`, `/documents/abc`, un fichero de `/assets/`, `/boot.js`, `/assets/no-existe.js` y `/` con `Host`
  `malo.example`
- **ENTONCES** (THEN) las seis respuestas llevan `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`,
  `Cross-Origin-Opener-Policy: same-origin`, `Permissions-Policy` y la misma `Content-Security-Policy`
- **Y** esa política contiene `default-src 'none'`, `script-src 'self'`, `style-src 'self'` y `frame-ancestors 'none'`, y no
  contiene `unsafe` ni `http`

### Requirement: Web sin secretos
Ni la imagen de la web, ni su entorno, ni los ficheros que sirve DEBEN (MUST NOT) contener la clave del LLM ni la contraseña de la
base de datos.

#### Scenario: Imagen y ficheros servidos
- **DADO** (GIVEN) la prueba de humo con la demo arrancada y la `POSTGRES_PASSWORD` aleatoria de esa ejecución
- **CUANDO** (WHEN) inspecciona el entorno del contenedor `web`, el historial de su imagen y los ficheros de
  `/usr/share/nginx/html`
- **ENTONCES** (THEN) el entorno no tiene `ANTHROPIC_API_KEY` ni `POSTGRES_PASSWORD`, y ni el historial ni los ficheros contienen la
  contraseña ni `"sk-ant"`
- **Y** `id -u` en el contenedor no es `0`

### Requirement: Actualizar una demo sin web
Arrancar esta versión sobre una demo anterior, sin servicio web, DEBE (MUST) conservar sus documentos y sus revisiones.

#### Scenario: De la demo sin web a la demo con web
- **DADO** (GIVEN) la prueba de humo, que arranca primero solo `postgres` y `backend`, y sube y rechaza `scripts/smoke/blanco.pdf`
- **CUANDO** (WHEN) ejecuta `up --build -d` con todos los servicios y pide el documento a través de la web
- **ENTONCES** (THEN) la respuesta es 200 con el mismo `id` y `review.status` `"REJECTED"`

### Requirement: Entorno de extremo a extremo sin LLM real
`scripts/e2e.sh` DEBE (MUST) arrancar las imágenes de la demo con un servidor falso de Anthropic, en el proyecto `docintel-e2e`, en
`127.0.0.1:28081`, con una clave falsa y sin salida a Internet para el backend. DEBE comprobarlo antes de enviar un PDF y abortar si
no se cumple. NO DEBE leer `.env` ni tocar la demo, y DEBE borrarlo todo al terminar, también si falla.

#### Scenario: Barreras contra el gasto
- **DADO** (GIVEN) `scripts/e2e.sh` con los contenedores arrancados y `ANTHROPIC_API_KEY=sk-ant-ficticia-0000` en el shell
- **CUANDO** (WHEN) hace sus comprobaciones previas en el contenedor `backend`
- **ENTONCES** (THEN) la clave es `sk-ant-falsa-e2e`, `/identidad` en la URL de proveedor de su entorno responde `docintel-llm-falso`, y abrir una conexión a
  `1.1.1.1`, puerto 443, falla
- **Y** al repetirlo con la clave de `compose.e2e.yaml` cambiada a `otra`, el script termina con un código distinto de 0, sin ejecutar
  Playwright ni enviar ningún PDF

#### Scenario: Ficheros del entorno
- **DADO** (GIVEN) `frontend/e2e/compose.e2e.yaml` y `scripts/e2e.sh`
- **CUANDO** (WHEN) los lee un test JUnit
- **ENTONCES** (THEN) la red `default` es `internal` y la red `puerta`, no. Solo `web` está en las dos; los demás servicios están solo en
  `default`
- **Y** el único puerto publicado es `"127.0.0.1:28081:8080"`, en `web`, y la clave del
  backend es el literal `sk-ant-falsa-e2e`
- **Y** todas las llamadas del script a `docker compose` llevan `-p docintel-e2e` y `--env-file`, y el script no contiene
  `127.0.0.1:8080` ni `127.0.0.1:3000`

#### Scenario: Limpieza del entorno
- **DADO** (GIVEN) una ejecución completa de `scripts/e2e.sh` y otra interrumpida con `SIGINT` con los contenedores en marcha
- **CUANDO** (WHEN) termina cada una
- **ENTONCES** (THEN) no queda ningún contenedor ni volumen con la etiqueta `com.docker.compose.project=docintel-e2e`
