## ADDED Requirements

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
DEBE cambiar el puerto publicado, a `127.0.0.1:18080`, para que se pueda ejecutar con la demo del usuario en marcha. NO
DEBE parar ni modificar la demo.

#### Scenario: Ficheros de la prueba de humo
- **DADO** (GIVEN) `scripts/smoke/compose.smoke.yaml` y `scripts/smoke-compose.sh`
- **CUANDO** (WHEN) los lee un test JUnit
- **ENTONCES** (THEN) `compose.smoke.yaml` solo define `services.backend.ports`, con la etiqueta `!override` y el único
  valor `"127.0.0.1:18080:8080"`
- **Y** el script no contiene `127.0.0.1:8080` ni `127.0.0.1/8080`

#### Scenario: Prueba de humo con la demo en marcha
- **DADO** (GIVEN) el puerto 8080 de `127.0.0.1` ocupado por otro proceso, como la demo del usuario
- **CUANDO** (WHEN) se ejecuta la prueba de humo
- **ENTONCES** (THEN) termina con código 0 y el otro proceso sigue escuchando en el puerto 8080

## MODIFIED Requirements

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
