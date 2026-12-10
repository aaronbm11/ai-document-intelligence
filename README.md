# AI Document Intelligence

Recibe PDF de facturas y albaranes, extrae sus datos con un LLM (Claude) y los convierte en datos estructurados,
validados y revisables por una persona. Backend en Java 21 + Spring Boot con PostgreSQL y web en React + TypeScript.

## Cómo levantarlo, en corto

1. Instala Docker con Compose v2.
2. `cp .env.example .env` y pon tu clave de Anthropic en `ANTHROPIC_API_KEY`.
3. `docker compose up --build`.
4. Abre **`http://127.0.0.1:3000`** y sube un PDF.

Los detalles están en [Arrancar la demo](#arrancar-la-demo).

## Stack tecnológico

| Parte | Tecnología |
|---|---|
| Backend | Java 21, Spring Boot 4.2 (monolito modular), Spring Data JPA, Flyway, Bean Validation |
| Lectura de PDF | Apache PDFBox para el texto y Tesseract para el OCR de páginas escaneadas |
| LLM | Claude (Anthropic), con el SDK oficial `anthropic-java` y salida estructurada con esquema JSON |
| Base de datos | PostgreSQL |
| Frontend | React 19 + TypeScript, Vite, Tailwind CSS + shadcn/ui, TanStack Query, Zod, pdf.js |
| Tests | JUnit 5, AssertJ y Testcontainers en el backend; Vitest y Playwright (con axe) en la web |
| Entorno | Docker Compose: PostgreSQL, backend y web (nginx, que también hace de proxy de la API) |
| Especificaciones | OpenSpec: cada cambio se especifica y se revisa antes de programarlo (`openspec/`) |

## Un proveedor de LLM intercambiable

La lógica de negocio no conoce a ningún proveedor de LLM. Solo usa dos interfaces propias del módulo `extraction`:

- `DocumentClassifier`: decide si el PDF es una factura, un albarán o un documento no soportado.
- `DocumentExtractor`: extrae los campos, cada uno con su valor, su página y la cita que lo respalda.

Claude es el primer proveedor y vive en un adaptador, `extraction/adapter/claude`. Es el único sitio del proyecto que importa
el SDK de Anthropic. Para añadir otro proveedor:

1. Crea un adaptador nuevo, por ejemplo `extraction/adapter/otro`, que implemente las dos interfaces.
2. Haz que devuelva los mismos resultados normalizados y lance `ExtractionFailedException` cuando falle.
3. Registra sus beans de Spring en lugar de los de Claude.

Como el resto del sistema no cambia, la validación, la revisión y la web funcionan igual con cualquier proveedor. Además, en
cada extracción se guardan el proveedor, el modelo exacto, la versión del prompt, los tokens, la latencia y el coste estimado.
Así se pueden comparar modelos.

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
cd backend && ./mvnw spring-boot:test-run -Dstart-class=com.docintel.TestBackendApplication
```

(El `pom.xml` fija la clase principal en `start-class`, así que hay que indicar la de los tests.)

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

## Evaluación de modelos

Compara Claude Haiku 5.5, Sonnet 5.5 y Opus 5.5 como extractores con el **pipeline real** sobre un dataset sintético
etiquetado (`evaluation/dataset/v1/`: 15 facturas, 8 albaranes y 3 documentos no soportados, 4 de ellos escaneados). El
clasificador es siempre el mismo (Haiku 5.5), así que su acierto se da aparte.

**Qué mide**, por modelo: acierto de la clasificación, acierto por campo de cabecera (global y en los campos con valor),
campos inventados, acierto de líneas y del desglose de IVA, citas sin respaldo, acuerdo con la decisión esperada, errores
sembrados detectados, latencia media y p90, tokens y coste estimado (total y por documento). La calidad se compara sobre
los documentos que los tres modelos han procesado y clasificado bien, y el informe nombra el modelo con mejor relación
calidad/coste (el más barato entre los que quedan a 2 puntos o menos del mejor acierto por campo).

**Regenerar el dataset** (gratis, sin LLM; con la misma versión de Java los bytes salen idénticos):

```bash
cd backend && ./mvnw -Pdataset -Dgroups=dataset test
```

**Órdenes**, siempre a mano y desde `backend/` (ningún test ni build lanza una evaluación):

```bash
# Plan de la piloto (inv-02 y dn-01): coste esperado y peor caso por modelo. No llama al LLM ni escribe nada.
./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="--run=2026-12-10 --phase=pilot"

# Piloto: gasta dinero. La clave se exporta solo en la shell de la orden.
ANTHROPIC_API_KEY=... ./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="--run=2026-12-10 --phase=pilot --confirm-spend"

# Pasada completa (los 26 documentos; salta los pares de la piloto). Se niega si la piloto no terminó bien.
ANTHROPIC_API_KEY=... ./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="--run=2026-12-10 --phase=full --confirm-spend"

# Recalcular el informe sin llamar al LLM.
./mvnw -Peval spring-boot:run -Dspring-boot.run.arguments="--run=2026-12-10 --phase=report"
```

Cada ejecución deja en `docs/evaluacion/<id>/` la huella (`run.json`), un intento por línea (`attempts.jsonl`, para
reanudar tras un corte con la misma orden) y el informe (`report.md` y `report.json`), sin la clave ni rutas absolutas.

**Tope global:** `--max-usd` (4 USD por defecto, como mucho 4,50) limita lo gastado **en todas las ejecuciones** de
`docs/evaluacion/`. Antes de cada par (documento, modelo), si lo gastado más su peor caso supera el tope, para sin llamar.
El coste es una estimación con los precios configurados, no la factura del proveedor.

**No cortes el proceso (Ctrl+C) mientras hace una llamada:** la llamada puede cobrarse sin quedar registrada en
`attempts.jsonl`, y entonces no cuenta para el tope. Si hay que pararlo, mejor esperar a que termine el par en curso (cada
par se anota en la salida en cuanto acaba).

**Coste esperado:** unos 0,11 USD la piloto y unos 1,5 USD la pasada completa (unos 2,2 USD con un 50 % de margen).

Códigos de salida: 0 (plan o fase terminada), 2 (argumentos no válidos o se niega antes de gastar), 3 (tope), 4
(interrumpida: se reanuda con la misma orden) y 5 (abortada: credenciales, configuración o petición rechazada).

### Resultados de la primera evaluación (2026-12-10)

Pasada completa sobre los 26 documentos del dataset v1, con un gasto real de 1,92 USD (informe completo en
[`docs/evaluacion/2026-12-10/report.md`](docs/evaluacion/2026-12-10/report.md)):

| | Haiku 5.5 | Sonnet 5.5 | Opus 5.5 |
|---|---|---|---|
| Campos de cabecera | 99,5 % | 99,5 % | 99,5 % |
| Líneas de detalle | 95,3 % | 73,3 % | 98,0 % |
| Datos inventados / citas sin respaldo | 0 / 0 % | 0 / 0 % | 0 / 0 % |
| Errores sembrados detectados | 6/6 | 6/6 | 6/6 |
| Latencia media | 8,7 s | 10,1 s | 15,8 s |
| Coste por documento | 0,0017 USD | 0,022 USD | 0,050 USD |

- **Conclusión: Haiku 5.5.** Tiene casi la misma calidad que Opus, cuesta unas 30 veces menos y es el más rápido.
- **Fallo común a los tres:** copian la retención (IRPF) en negativo, tal como aparece en el PDF. El prompt no dice qué
  signo usar, así que se corregirá en una versión nueva del prompt.
- **Sonnet** devolvió solo 3 de las 40 líneas de una factura de tres páginas. La validación en Java lo detectó, porque la
  suma no cuadraba, y la mandó a revisión.
- **Limitación:** el dataset es sintético y pequeño. Diferencias de uno o dos puntos no son concluyentes.

