# AI Document Intelligence

Recibe PDF de facturas y albaranes, extrae sus datos con un LLM (Claude) y los convierte en datos estructurados,
validados y revisables por una persona. Backend en Java 21 + Spring Boot con PostgreSQL.

## Requisitos

- Docker con Compose v2.
- Para desarrollar: Java 21 (el proyecto trae `./mvnw`).

## Arrancar la demo

```bash
cp .env.example .env    # cambia POSTGRES_PASSWORD y, si quieres usar el LLM, rellena ANTHROPIC_API_KEY
docker compose up --build
```

La API escucha solo en `http://127.0.0.1:8080`. Sin `ANTHROPIC_API_KEY`, la demo arranca y el procesado de un PDF con
texto responde 503.

> **Aviso de coste:** con clave, cada documento **nuevo** llama a la API de Anthropic y cuesta dinero. Subir otra vez
> el mismo PDF devuelve el documento guardado sin volver a llamar al LLM.

```bash
# Subir un PDF: 201 con Location si es nuevo, 200 si ya estaba guardado
curl -i -F "file=@factura.pdf" http://127.0.0.1:8080/api/documents

# Consultar un documento guardado (en inglés con Accept-Language: en)
curl -i http://127.0.0.1:8080/api/documents/<id>
```

Parar: `docker compose down`. Parar y **borrar los datos** (el volumen de PostgreSQL): `docker compose down -v`.

## Tests y prueba de humo

- `cd backend && ./mvnw verify`: necesita Docker en marcha, porque los tests usan PostgreSQL con Testcontainers.
  Ningún test llama al LLM real.
- `scripts/smoke-compose.sh`: arranca la demo con su propio proyecto (`docintel-smoke`) y su propio fichero de entorno,
  sin leer tu `.env` y con la clave vacía (no cuesta dinero). Comprueba los errores, un documento guardado que
  sobrevive al reinicio y los secretos, y lo borra todo al terminar. Necesita `curl`, `jq` y el puerto 8080 libre.

Testcontainers encuentra Docker Desktop en Linux sin configuración (`~/.docker/desktop/docker.sock`). Con otro
socket, define `DOCKER_HOST` (por ejemplo, `DOCKER_HOST=unix:///ruta/docker.sock ./mvnw verify`).

## Desarrollo sin Compose

```bash
cd backend && ./mvnw spring-boot:test-run
```

Lanza `TestBackendApplication` contra un PostgreSQL efímero de Testcontainers: no hace falta construir la imagen, pero
los datos se pierden al pararla.
