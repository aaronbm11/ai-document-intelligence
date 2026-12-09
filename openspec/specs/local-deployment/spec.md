# local-deployment Specification

## Purpose

Define la demo local con Docker Compose: PostgreSQL con sus datos en un volumen, el backend en una imagen propia con Tesseract y la
web en una imagen con nginx, que hace de proxy de la API. Todo se publica solo en la interfaz de bucle local, con los secretos fuera
de las imágenes y del repositorio. Define también el entorno de extremo a extremo, que usa esas imágenes con un LLM falso. En sus
escenarios:

- **«Los ficheros de despliegue»** son `compose.yaml` (raíz), `backend/Dockerfile`, `backend/.dockerignore`, `.env.example` y
  `.gitignore`, leídos por un test JUnit estático que corre en `./mvnw verify`. `compose.yaml` se interpreta como YAML.
- **«La prueba de humo»** es `scripts/smoke-compose.sh`, ejecutada con Docker en marcha. Usa:
  - `docker compose -f compose.yaml -f scripts/smoke/compose.smoke.yaml -p docintel-smoke`, donde el segundo fichero solo
    cambia los puertos publicados a `127.0.0.1:18080` (backend) y `127.0.0.1:18081` (web), para no chocar con la demo del usuario;
  - un fichero de entorno temporal propio (`--env-file`), con `POSTGRES_DB=docintel`, `POSTGRES_USER=docintel`, una
    `POSTGRES_PASSWORD` aleatoria generada en cada ejecución y `ANTHROPIC_API_KEY=sk-ant-ficticia-0000`;
  - `ANTHROPIC_API_KEY` exportada vacía en el shell, que tiene prioridad sobre el fichero de entorno.
  Nunca lee el `.env` del usuario y nunca llama al LLM real.

## Requirements

### Requirement: Servicio PostgreSQL
`compose.yaml` DEBE (MUST) definir el servicio `postgres` con:

- una imagen `postgres:<mayor>.<menor>` fija, igual a la de Testcontainers;
- un `healthcheck` con `pg_isready`;
- el volumen con nombre `pgdata` en `/var/lib/postgresql/data`;
- `POSTGRES_DB`, `POSTGRES_USER` y `POSTGRES_PASSWORD` obligatorias, tomadas de `.env`.

NO DEBE publicar ningún puerto.

#### Scenario: Definición del servicio postgres
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se lee el servicio `postgres` de `compose.yaml`
- **ENTONCES** (THEN) `image` cumple `^postgres:\d+\.\d+(-[a-z0-9]+)?$` y es igual a `PostgresTestcontainer.IMAGE`
- **Y** `healthcheck.test` contiene `"pg_isready"`
- **Y** `volumes` contiene `"pgdata:/var/lib/postgresql/data"` y el bloque `volumes` de primer nivel declara `pgdata`
- **Y** el servicio no tiene la clave `ports`
- **Y** los valores de `POSTGRES_DB`, `POSTGRES_USER` y `POSTGRES_PASSWORD` empiezan, respectivamente, por
  `"${POSTGRES_DB:?"`, `"${POSTGRES_USER:?"` y `"${POSTGRES_PASSWORD:?"`

#### Scenario: Falta la contraseña de la base de datos
- **DADO** (GIVEN) la prueba de humo, con `POSTGRES_DB=docintel` y `POSTGRES_USER=docintel` en el entorno y sin
  `POSTGRES_PASSWORD`
- **CUANDO** (WHEN) ejecuta `env -u POSTGRES_PASSWORD POSTGRES_DB=docintel POSTGRES_USER=docintel docker compose -f
  compose.yaml --env-file /dev/null config`
- **ENTONCES** (THEN) el comando termina con un código distinto de 0 y su salida de error nombra `POSTGRES_PASSWORD`

### Requirement: Imagen del backend
`backend/Dockerfile` DEBE (MUST) cumplir estas condiciones:

- ser multietapa, con imágenes de Maven y de Temurin 21 JRE con etiqueta fija (ni `latest` ni sin versión);
- instalar `tesseract-ocr` y `tesseract-ocr-spa`;
- ejecutar la aplicación con un usuario no root;
- no declarar secretos.

`backend/.dockerignore` DEBE excluir `.env`, `target` y `.git`.

#### Scenario: Contenido del Dockerfile
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se leen las líneas de `backend/Dockerfile`
- **ENTONCES** (THEN) hay al menos 2 instrucciones `FROM`. Cada imagen tiene una etiqueta que contiene un dígito y
  no es `latest`, y la última `FROM` es `eclipse-temurin` con una etiqueta que contiene `"21"` y `"jre"`
- **Y** alguna instrucción `RUN` instala `tesseract-ocr` y `tesseract-ocr-spa`
- **Y** la última instrucción `USER` existe y no es `root` ni `0`
- **Y** ninguna línea contiene `"ANTHROPIC_API_KEY"`, `"POSTGRES_PASSWORD"`, `"SPRING_DATASOURCE_PASSWORD"` ni
  `"sk-ant"`

#### Scenario: Ficheros excluidos del contexto de construcción
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se leen las líneas de `backend/.dockerignore`
- **ENTONCES** (THEN) contienen `.env`, `target` y `.git`, cada uno en su propia línea, con o sin `/` final

#### Scenario: Tesseract y usuario en el contenedor
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) ejecuta `tesseract --list-langs` e `id -u` dentro del contenedor `backend`
- **ENTONCES** (THEN) la lista de idiomas contiene `spa` y el UID no es `0`

### Requirement: Red de la demo
El contenedor del backend DEBE (MUST) escuchar en `0.0.0.0` mediante la variable `SERVER_ADDRESS`, definida en
`compose.yaml` y no en el `Dockerfile`, sin cambiar `server.address=127.0.0.1` de `application.properties`. Compose
DEBE publicar el puerto solo como `127.0.0.1:8080:8080`; en la prueba de humo, solo como `127.0.0.1:18080:8080`.

#### Scenario: Puerto y dirección en los ficheros
- **DADO** (GIVEN) los ficheros de despliegue y `backend/src/main/resources/application.properties`
- **CUANDO** (WHEN) se leen
- **ENTONCES** (THEN) el servicio `backend` tiene `environment.SERVER_ADDRESS` `"0.0.0.0"` y `ports` exactamente
  `["127.0.0.1:8080:8080"]`
- **Y** `application.properties` contiene la línea `server.address=127.0.0.1` y `backend/Dockerfile` no contiene
  `"SERVER_ADDRESS"`

#### Scenario: Puerto publicado solo en local
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) ejecuta `docker compose port backend 8080` y envía una petición a
  `http://127.0.0.1:18080/api/inexistente`
- **ENTONCES** (THEN) el puerto publicado es `"127.0.0.1:18080"` y la respuesta es 404 con `type`
  `"urn:docintel:problem:not-found"`

### Requirement: Clave del LLM en tiempo de ejecución
`ANTHROPIC_API_KEY` DEBE (MUST) llegar al contenedor solo en tiempo de ejecución, como `${ANTHROPIC_API_KEY:-}` en el
`environment` del servicio `backend`. Ningún servicio DEBE usar `env_file`. Sin clave, la aplicación DEBE arrancar, y
`POST /api/documents` con un PDF con texto DEBE responder 503 `llm-not-configured`.

#### Scenario: Clave en compose.yaml
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se lee `compose.yaml`
- **ENTONCES** (THEN) `services.backend.environment.ANTHROPIC_API_KEY` es exactamente `"${ANTHROPIC_API_KEY:-}"`
- **Y** ningún servicio tiene la clave `env_file`

#### Scenario: Demo sin clave
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) envía `scripts/smoke/factura.pdf` a `POST http://127.0.0.1:18080/api/documents`
- **ENTONCES** (THEN) la respuesta es 503 con `type` `"urn:docintel:problem:llm-not-configured"`

#### Scenario: Clave de .env ignorada por la prueba de humo
- **DADO** (GIVEN) la prueba de humo, cuyo fichero de entorno temporal tiene `ANTHROPIC_API_KEY=sk-ant-ficticia-0000`
  mientras el shell exporta `ANTHROPIC_API_KEY` vacía
- **CUANDO** (WHEN) arranca la demo y envía `scripts/smoke/factura.pdf`
- **ENTONCES** (THEN) la comprobación previa encuentra la clave vacía dentro del contenedor, y el envío responde 503
  `llm-not-configured`, no 502 `llm-authentication-failed`
- **Y** la salida del script no contiene `"sk-ant-ficticia-0000"`
- **Y** todas las líneas del script que llaman a `docker compose` contienen `--env-file`, según una comprobación con
  `grep`
- **Y** si existe `.env` en la raíz, su `mtime` es el mismo antes y después de ejecutar el script

### Requirement: Orden de arranque y conexión a la base de datos
El servicio `backend` DEBE (MUST) declarar `depends_on` de `postgres` con `condition: service_healthy`. DEBE
conectarse con `SPRING_DATASOURCE_URL` `jdbc:postgresql://postgres:5432/${POSTGRES_DB…}` y con el usuario y la
contraseña tomados de las mismas variables `POSTGRES_*`.

#### Scenario: Dependencia y conexión en compose.yaml
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se lee el servicio `backend`
- **ENTONCES** (THEN) `depends_on.postgres.condition` es `"service_healthy"`
- **Y** `environment.SPRING_DATASOURCE_URL` empieza por `"jdbc:postgresql://postgres:5432/${POSTGRES_DB"`
- **Y** `environment.SPRING_DATASOURCE_USERNAME` empieza por `"${POSTGRES_USER"` y
  `environment.SPRING_DATASOURCE_PASSWORD` empieza por `"${POSTGRES_PASSWORD"`

### Requirement: Secretos fuera del repositorio y de la imagen
`.env` DEBE (MUST) estar en `.gitignore`. `.env.example` DEBE subirse con valores de ejemplo para `POSTGRES_DB`,
`POSTGRES_USER` y `POSTGRES_PASSWORD`, y con `ANTHROPIC_API_KEY` vacía. Ni la configuración de la imagen, ni su
historial, ni los logs del backend DEBEN contener la clave ni la contraseña.

#### Scenario: .env.example y .gitignore
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se leen `.env.example` y `.gitignore`
- **ENTONCES** (THEN) `.env.example` define exactamente las claves `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`
  y `ANTHROPIC_API_KEY`, las tres primeras no vacías y `ANTHROPIC_API_KEY` vacía, y no contiene `"sk-ant"`
- **Y** `.gitignore` contiene las líneas `.env` y `!.env.example`

#### Scenario: Imagen y logs sin secretos
- **DADO** (GIVEN) la prueba de humo con la demo arrancada y la `POSTGRES_PASSWORD` aleatoria de esa ejecución
- **CUANDO** (WHEN) inspecciona `docker image inspect` y `docker history --no-trunc` de la imagen del backend, y
  `docker compose logs backend`
- **ENTONCES** (THEN) la configuración de la imagen no tiene ninguna variable `ANTHROPIC_API_KEY`, `POSTGRES_PASSWORD`
  ni `SPRING_DATASOURCE_PASSWORD`
- **Y** ni el historial ni los logs contienen la contraseña ni `"sk-ant"`

### Requirement: Datos de la demo tras reiniciar
Los documentos guardados DEBEN (MUST) seguir disponibles después de `docker compose down` sin `-v` seguido de
`docker compose up`, porque los datos de PostgreSQL viven en el volumen con nombre.

#### Scenario: Documento sin texto tras recrear los contenedores
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN):
  1. envía `scripts/smoke/blanco.pdf` y recibe 201 con un `id`;
  2. ejecuta `docker compose down` sin `-v` y `docker compose up -d`;
  3. espera a que el backend responda;
  4. pide `GET /api/documents/{id}`
- **ENTONCES** (THEN) la primera respuesta tiene `outcome` `"NO_TEXT"` y `llm.calls` `[]`
- **Y** el `GET` responde 200 con el mismo `id` y `outcome` `"NO_TEXT"`
- **Y** volver a enviar `scripts/smoke/blanco.pdf` responde 200 con el mismo `id`

### Requirement: Prueba de humo sin LLM real
`scripts/smoke-compose.sh` DEBE (MUST):

- usar el proyecto `docintel-smoke` y su propio fichero de entorno, sin leer el `.env` del usuario;
- ejecutar `down -v` al empezar y al terminar, también si falla o se interrumpe;
- abortar si la clave no está vacía dentro del contenedor antes de enviar un PDF;
- salir con código distinto de 0 si falla una comprobación.

NO DEBE llamar al LLM real. `compose.yaml` NO DEBE fijar `container_name`.

#### Scenario: Fichero que no es PDF en la demo
- **DADO** (GIVEN) la prueba de humo con la demo arrancada
- **CUANDO** (WHEN) envía los bytes `"PK\u0003\u0004"` seguidos de 100 bytes `0x00` en la parte `file`
- **ENTONCES** (THEN) la respuesta es 422 con `type` `"urn:docintel:problem:file-not-a-pdf"`

#### Scenario: Limpieza al terminar
- **DADO** (GIVEN) dos ejecuciones de la prueba de humo: una completa con éxito y otra lanzada con
  `timeout -s INT 12 scripts/smoke-compose.sh`, que la interrumpe con la demo ya lanzada
- **CUANDO** (WHEN) termina cada una y se ejecutan
  `docker ps -a --filter label=com.docker.compose.project=docintel-smoke -q` y
  `docker volume ls -q --filter name=docintel-smoke_pgdata`
- **ENTONCES** (THEN) la ejecución interrumpida termina con el código `124` de `timeout`
- **Y** las dos órdenes no devuelven nada después de ninguna de las dos ejecuciones

#### Scenario: Sin nombres de contenedor fijos
- **DADO** (GIVEN) los ficheros de despliegue
- **CUANDO** (WHEN) se leen los servicios de `compose.yaml`
- **ENTONCES** (THEN) ningún servicio tiene la clave `container_name`, de modo que la prueba de humo y la demo del
  usuario no chocan por nombre

#### Scenario: PDF de la prueba de humo
- **DADO** (GIVEN) `scripts/smoke/factura.pdf` y `scripts/smoke/blanco.pdf`
- **CUANDO** (WHEN) un test JUnit los procesa con `PdfTextExtractor` y un OCR falso que responde sin texto
- **ENTONCES** (THEN) `factura.pdf` tiene 1 página con origen `NATIVE` cuyo texto contiene `"FACTURA Nº F-2026/001"`
- **Y** `blanco.pdf` tiene 1 página con origen `EMPTY` y el aviso `NO_TEXT_IN_DOCUMENT`

### Requirement: Revisión en la prueba de humo
La prueba de humo DEBE (MUST) comprobar, sin llamar al LLM, que la demo lista los documentos pendientes, devuelve el PDF
original y rechaza un documento, y que el rechazo sobrevive a recrear los contenedores.

#### Scenario: Rechazo de un documento en blanco
- **DADO** (GIVEN) la prueba de humo, con `scripts/smoke/blanco.pdf` ya subido y su `id`
- **CUANDO** (WHEN):
  1. pide `GET /api/documents?reviewStatus=PENDING`;
  2. descarga `GET /api/documents/{id}/content`;
  3. envía `{"version": 0, "reviewer": "Prueba de humo", "reason": "Página en blanco"}` a
     `POST /api/documents/{id}/review/rejection`;
  4. recrea los contenedores sin borrar el volumen y pide `GET /api/documents/{id}`
- **ENTONCES** (THEN) la lista contiene ese `id` y el PDF descargado es igual, byte a byte, a `scripts/smoke/blanco.pdf`
- **Y** el rechazo responde 200 con `review.status` `"REJECTED"`
- **Y** el último `GET` responde 200 con `review.status` `"REJECTED"` y `review.version` `1`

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

### Requirement: Flujo de eventos en la prueba de humo
La prueba de humo DEBE (MUST) comprobar el flujo de eventos de `POST /api/documents` en la demo, con la clave vacía y sin
llamar al LLM.

#### Scenario: Flujo sin clave y flujo de un duplicado
- **DADO** (GIVEN) la prueba de humo, con la clave vacía ya comprobada dentro del contenedor y `scripts/smoke/blanco.pdf` ya
  subido, antes de recrear los contenedores
- **CUANDO** (WHEN) envía `scripts/smoke/factura.pdf` y `scripts/smoke/blanco.pdf` con `Accept: text/event-stream`
- **ENTONCES** (THEN) el flujo de `factura.pdf` tiene exactamente `step` `PDF_READING`, `step` `CLASSIFICATION` con `model`
  `"claude-haiku-5-5"` y `error` con `status` `503` y `type` `"urn:docintel:problem:llm-not-configured"`
- **Y** el de `blanco.pdf` tiene un único evento, `document`, con `created` `false` y el `id` ya conocido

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
