# AI Document Intelligence

Recibe PDF de facturas y albaranes, extrae sus datos con un LLM (Claude) y los convierte en datos estructurados,
validados y revisables por una persona. Backend en Java 21 + Spring Boot con PostgreSQL y web en React + TypeScript.

## Requisitos

- Docker con Compose v2.
- Para desarrollar: Java 21 (el proyecto trae `./mvnw`) y, para la web, Node 26.

## Arrancar la demo

```bash
cp .env.example .env    # cambia POSTGRES_PASSWORD y, si quieres usar el LLM, rellena ANTHROPIC_API_KEY
docker compose up --build
```

Abre **`http://127.0.0.1:3000`**: sube un PDF, mira cada paso del procesado y revisa el resultado, con cada dato señalado
sobre el PDF. Puedes corregirlo, aprobarlo o rechazarlo. La web está en castellano y en inglés, con tema claro y oscuro.

Solo se puede abrir desde tu ordenador. Sin `ANTHROPIC_API_KEY`, la demo arranca, pero un PDF con texto no se puede
procesar.

> **Aviso de coste:** con clave, cada documento **nuevo** llama a la API de Anthropic y cuesta dinero. Subir otra vez
> el mismo PDF devuelve el documento guardado sin volver a llamar al LLM.

**Si ya tenías una demo creada**, `docker compose up --build -d` añade la web y conserva los datos.
`docker compose down -v` los borra.

### Usar la API

La API escucha solo en `http://127.0.0.1:8080`. Sin `ANTHROPIC_API_KEY`, el procesado de un PDF con texto responde 503.

```bash
# Subir un PDF: 201 con Location si es nuevo, 200 si ya estaba guardado
curl -i -F "file=@factura.pdf" http://127.0.0.1:8080/api/documents

# Consultar un documento guardado (en inglés con Accept-Language: en)
curl -i http://127.0.0.1:8080/api/documents/<id>
```

### Ver el progreso de una subida

Procesar un PDF nuevo puede tardar unos 20 segundos. Con `Accept: text/event-stream`, la misma subida avisa al empezar
cada paso, con eventos SSE que llegan a medida que ocurren (`-N` hace que `curl` los muestre sin esperar):

```bash
curl -N -H "Accept: text/event-stream" -F "file=@factura.pdf" http://127.0.0.1:8080/api/documents
```

```
event: step
data: {"step":"CLASSIFICATION","provider":"anthropic","model":"claude-haiku-5-5"}
```

| Evento | Cuándo | Datos |
|---|---|---|
| `step` | Al empezar a leer el PDF | `step`: `PDF_READING` |
| `step` | Al empezar el OCR de una página que lo necesita | `step`: `OCR`, `page` y `pageCount` |
| `step` | Al empezar a clasificar con el LLM | `step`: `CLASSIFICATION`, `provider` y `model` |
| `step` | Al empezar a extraer con el LLM | `step`: `EXTRACTION`, `documentType`, `provider` y `model` |
| `step` | Al empezar a validar los datos | `step`: `VALIDATION` |
| `document` | Al final, con el documento guardado | `created` (`false` si ya lo estaba), `location` (`null` si ya lo estaba) y `document` |
| `error` | Al final, si el procesado falla | El mismo Problem Details que sin el flujo, con su `status` |

- Solo aparecen los pasos que ocurren: un PDF ya guardado no tiene ninguno y uno en blanco no llega al LLM.
- El flujo responde 200 aunque el procesado falle: el código está en el `status` del evento `error`. Los errores de la
  propia petición (400, 406, 413 y 415) conservan su código HTTP.
- **Si se corta la conexión**, el procesado sigue y, si termina bien, el documento se guarda. Un flujo sin `document` ni
  `error` al final no dice si se ha guardado: vuelve a subir el mismo PDF. Si ya estaba guardado, lo recibes sin llamar
  al LLM; si el primer procesado aún no ha terminado, las llamadas al LLM se repiten.

### Revisar un documento con la API

Cada documento tiene un estado de revisión: `NOT_REQUIRED`, `PENDING`, `APPROVED` o `REJECTED`. Los datos originales del
LLM no cambian nunca: los corregidos, su validación y el historial están en el campo `review` de la respuesta. Ninguna de
estas rutas llama al LLM.

```bash
# Lista de documentos pendientes (sin reviewStatus, todos; page empieza en 0 y size va de 1 a 100)
curl -i "http://127.0.0.1:8080/api/documents?reviewStatus=PENDING&page=0&size=20"

# PDF original
curl -o documento.pdf http://127.0.0.1:8080/api/documents/<id>/content

# Corregir: SET cambia un campo (o lo vacía con null), ADD añade una línea y REMOVE la borra
curl -i -H "Content-Type: application/json" \
  -d '{"version": 0, "reviewer": "Ana López", "changes": [{"op": "SET", "path": "total", "value": "181.50"}]}' \
  http://127.0.0.1:8080/api/documents/<id>/review/corrections

# Aprobar: el motivo solo es obligatorio si la validación actual no es VALID
curl -i -H "Content-Type: application/json" \
  -d '{"version": 1, "reviewer": "Ana López"}' \
  http://127.0.0.1:8080/api/documents/<id>/review/approval

# Rechazar: el motivo es siempre obligatorio
curl -i -H "Content-Type: application/json" \
  -d '{"version": 1, "reviewer": "Ana López", "reason": "Factura duplicada"}' \
  http://127.0.0.1:8080/api/documents/<id>/review/rejection
```

`version` es el `review.version` que estabas viendo. Si otra persona ha revisado el documento entretanto, la respuesta es
409 y hay que volver a cargarlo. Un documento aprobado o rechazado ya no admite cambios.

> **Aviso:** la demo no tiene usuarios ni contraseñas. **Nadie comprueba el nombre de `reviewer`**: es lo que escribe
> quien hace la petición, no una firma.

### Parar

Parar: `docker compose down`. Parar y **borrar los datos** (el volumen de PostgreSQL): `docker compose down -v`.

### Actualizar una demo con datos

Al arrancar una versión nueva, la base de datos se actualiza sola y no hay vuelta atrás: la imagen anterior a la revisión
humana no puede guardar documentos después de la migración. Antes de actualizar, haz una copia con la demo en marcha:

```bash
docker compose exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' > ~/docintel-copia.sql
```

> **Aviso:** la copia contiene las facturas y sus datos. Guárdala fuera del proyecto y no la subas al repositorio.

Para restaurarla hace falta una base de datos vacía. `down -v` **borra los datos actuales**: comprueba antes, con
`tail`, que la copia está completa: tiene que salir `PostgreSQL database dump complete`.

```bash
tail -5 ~/docintel-copia.sql
docker compose down -v
docker compose up -d --wait postgres    # solo la base de datos, vacía y sin que el backend cree las tablas
docker compose exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 --single-transaction -U "$POSTGRES_USER" "$POSTGRES_DB"' < ~/docintel-copia.sql
docker compose up --build -d
```

La última orden arranca la versión del código que tengas descargada. Para volver a la anterior, cambia antes a su commit.

## Tests y prueba de humo

- `cd backend && ./mvnw verify`: necesita Docker en marcha, porque los tests usan PostgreSQL con Testcontainers.
  Ningún test llama al LLM real.
- `scripts/smoke-compose.sh`: arranca la demo con su propio proyecto (`docintel-smoke`) y su propio fichero de entorno,
  sin leer tu `.env` y con la clave vacía (no cuesta dinero). Comprueba los errores, el flujo de eventos, un
  documento guardado y rechazado que sobrevive al reinicio, la web y los secretos, y lo borra todo al terminar. Usa los
  puertos 18080 y 18081, así que se puede lanzar con la demo en marcha. Necesita `curl`, `jq`, `openssl` y esos puertos
  libres.
- `cd frontend && npm ci && npm run check`: tipos, lint, tests y build de la web. No necesita Docker.
- `scripts/e2e.sh`: prueba la web con Chromium y Firefox contra las imágenes de la demo y un LLM falso, en una red sin
  salida a Internet (no cuesta dinero). Usa su propio proyecto (`docintel-e2e`) y el puerto 28081, y lo borra todo al
  terminar. Los argumentos se pasan a Playwright: `scripts/e2e.sh --grep @capturas` guarda capturas de todas las pantallas
  en `frontend/e2e/capturas/`. La primera vez hay que descargar los navegadores:

  ```bash
  cd frontend && npm ci && npx playwright install chromium firefox
  ```

Testcontainers encuentra Docker Desktop en Linux sin configuración (`~/.docker/desktop/docker.sock`). Con otro
socket, define `DOCKER_HOST` (por ejemplo, `DOCKER_HOST=unix:///ruta/docker.sock ./mvnw verify`).

## Desarrollo sin Compose

```bash
cd backend && ./mvnw spring-boot:test-run
```

Lanza `TestBackendApplication` contra un PostgreSQL efímero de Testcontainers: no hace falta construir la imagen, pero
los datos se pierden al pararla.

Para la web, con recarga al guardar un fichero:

```bash
cd frontend && npm ci && npm run dev
```

`npm run dev` envía `/api` a `http://127.0.0.1:8080`. Si ahí está tu demo, usa **sus datos y su clave**, así que subir un PDF
nuevo cuesta dinero. `DOCINTEL_API` apunta a otro backend: `DOCINTEL_API=http://127.0.0.1:18080 npm run dev`.

### Regenerar el contrato

`frontend/contract/` tiene respuestas reales de la API, que usan los tests de la web. Los tests del backend fallan si dejan
de coincidir. Al cambiar la API, regenéralos y revisa las diferencias:

```bash
cd backend && ./mvnw test -Dtest=ApiContractFilesTest -Dcontract.update=true
```
