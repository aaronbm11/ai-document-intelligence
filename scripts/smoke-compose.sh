#!/usr/bin/env bash
# Prueba de humo de la demo con Docker Compose (add-persistence-docker, decisión 11 del diseño).
#
# - Usa su propio proyecto (docintel-smoke, con su propio volumen) y su propio fichero de entorno temporal: nunca lee
#   el .env del usuario ni toca los datos de su demo.
# - Publica su propio puerto, el 18080 (scripts/smoke/compose.smoke.yaml): se puede lanzar con la demo en marcha.
# - Nunca llama al LLM real: exporta ANTHROPIC_API_KEY vacía (el shell tiene prioridad en la interpolación sobre el
#   fichero de entorno, que lleva una clave ficticia) y comprueba dentro del contenedor que la clave está vacía antes
#   de enviar ningún PDF. Si el forzado fallara, la clave ficticia daría un 401 gratuito, no un gasto.
# - Limpia (down -v y el fichero temporal) al empezar y al terminar, también si falla o se interrumpe.
# - Sale con un código distinto de 0 si falla cualquier comprobación.
#
# Uso, desde cualquier sitio y con Docker en marcha: scripts/smoke-compose.sh
# Requisitos: Docker con Compose v2, curl, jq y openssl. El puerto 18080 de 127.0.0.1 debe estar libre.
set -euo pipefail

cd "$(dirname "$0")/.."

# Salida y errores originales en 3 y 4: el trap puede ejecutarse durante una orden con >/dev/null 2>&1 y heredar esas
# redirecciones, así que la limpieza y el aviso de interrupción escriben siempre en 3 y 4.
exec 3>&1 4>&2

PROJECT=docintel-smoke
# Spec: local-deployment / Requirement: Puerto propio de la prueba de humo / Scenario: Prueba de humo con la demo en marcha
# Todo el script usa este puerto: con el 8080 ocupado termina igual y no toca a quien lo usa.
PORT=18080
BASE_URL="http://127.0.0.1:${PORT}"
SMOKE_DIR=scripts/smoke

# Clave vacía en el shell: tiene prioridad sobre la clave ficticia del fichero de entorno.
export ANTHROPIC_API_KEY=

TMP_ENV="$(mktemp)"
WORK_DIR="$(mktemp -d)"
if command -v openssl >/dev/null 2>&1; then
    DB_PASSWORD="$(openssl rand -hex 16)"
else
    DB_PASSWORD="$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')"
fi
{
    echo "POSTGRES_DB=docintel"
    echo "POSTGRES_USER=docintel"
    echo "POSTGRES_PASSWORD=${DB_PASSWORD}"
    echo "ANTHROPIC_API_KEY=sk-ant-ficticia-0000"
} > "$TMP_ENV"

# Todas las órdenes de Compose pasan por aquí, siempre con el proyecto y el fichero de entorno propios.
compose() {
    docker compose -f compose.yaml -f "$SMOKE_DIR/compose.smoke.yaml" -p "$PROJECT" --env-file "$TMP_ENV" "$@"
}

# Spec: local-deployment / Requirement: Prueba de humo sin LLM real / Scenario: Limpieza al terminar
# down -v al empezar (más abajo) y en el trap de EXIT, INT y TERM, que borra también el fichero de entorno temporal.
CLEANED=0
cleanup() {
    if [ "$CLEANED" = 1 ]; then
        return
    fi
    CLEANED=1
    echo "Limpieza: down -v del proyecto ${PROJECT}" >&3
    compose down -v --remove-orphans >/dev/null 2>&1 || true
    rm -f "$TMP_ENV"
    rm -f "$WORK_DIR"/*
    rmdir "$WORK_DIR" 2>/dev/null || true
}
trap cleanup EXIT
trap 'echo "Interrumpida" >&4; cleanup; exit 130' INT TERM

fail() {
    echo "FALLO: $*" >&2
    exit 1
}

ok() {
    echo "OK: $*"
}

# POST multipart de un fichero; escribe el cuerpo en $WORK_DIR/body.json y devuelve el código HTTP.
post_file() {
    curl -s -o "$WORK_DIR/body.json" -w '%{http_code}' -F "file=@$1;filename=$(basename "$1")" "$BASE_URL/api/documents"
}

# POST de un JSON a una ruta; igual que post_file.
post_json() {
    curl -s -o "$WORK_DIR/body.json" -w '%{http_code}' -H 'Content-Type: application/json' -d "$2" "$BASE_URL$1"
}

# POST de un fichero pidiendo el flujo de eventos; deja los nombres en events.txt y los datos, uno por línea, en
# data.jsonl, y devuelve el código HTTP.
post_stream() {
    curl -s --max-time 60 -o "$WORK_DIR/stream.txt" -w '%{http_code}' -H 'Accept: text/event-stream' \
        -F "file=@$1;filename=$(basename "$1")" "$BASE_URL/api/documents"
    sed -n 's/^event: //p' "$WORK_DIR/stream.txt" > "$WORK_DIR/events.txt"
    sed -n 's/^data: //p' "$WORK_DIR/stream.txt" > "$WORK_DIR/data.jsonl"
}

# Nombres de los eventos del último flujo, separados por espacios.
events() {
    paste -sd ' ' "$WORK_DIR/events.txt"
}

# Expresión de jq sobre la lista con los datos de los eventos del último flujo.
event_data() {
    jq -rs "$1" "$WORK_DIR/data.jsonl"
}

get_path() {
    curl -s -o "$WORK_DIR/body.json" -w '%{http_code}' "$BASE_URL$1"
}

body() {
    jq -r "$1" "$WORK_DIR/body.json"
}

wait_backend() {
    local deadline=$((SECONDS + 120))
    until [ "$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/api/inexistente" || true)" = "404" ]; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            compose logs backend | tail -40 >&2 || true
            fail "el backend no responde en 120 s"
        fi
        sleep 2
    done
}

# Restos de una ejecución anterior.
compose down -v --remove-orphans >/dev/null 2>&1 || true

if (exec 3<>"/dev/tcp/127.0.0.1/${PORT}") 2>/dev/null; then
    fail "el puerto 127.0.0.1:${PORT} está ocupado; para lo que lo use y vuelve a lanzar la prueba"
fi

# Spec: local-deployment / Requirement: Servicio PostgreSQL / Scenario: Falta la contraseña de la base de datos
if env -u POSTGRES_PASSWORD POSTGRES_DB=docintel POSTGRES_USER=docintel docker compose -f compose.yaml --env-file /dev/null config >/dev/null 2>"$WORK_DIR/config.err"; then
    fail "compose config sin POSTGRES_PASSWORD debería fallar"
fi
grep -q POSTGRES_PASSWORD "$WORK_DIR/config.err" || fail "el error de compose config no nombra POSTGRES_PASSWORD"
ok "sin POSTGRES_PASSWORD, compose config falla y la nombra"

echo "Arrancando la demo (up --build -d)..."
compose up --build -d --quiet-pull >/dev/null 2>&1 || fail "up --build -d ha fallado"
wait_backend
ok "el backend responde"

# Spec: local-deployment / Requirement: Clave del LLM en tiempo de ejecución / Scenario: Clave de .env ignorada por la prueba de humo
# Salvaguarda de coste: si la clave no está vacía dentro del contenedor, se aborta sin imprimirla.
compose exec -T backend sh -c 'test -z "$ANTHROPIC_API_KEY"' \
    || fail "ANTHROPIC_API_KEY no está vacía dentro del contenedor: se aborta antes de enviar ningún PDF"
ok "la clave está vacía dentro del contenedor"

# Spec: local-deployment / Requirement: Red de la demo / Scenario: Puerto publicado solo en local
[ "$(compose port backend 8080)" = "127.0.0.1:${PORT}" ] || fail "el puerto publicado no es 127.0.0.1:${PORT}"
[ "$(get_path /api/inexistente)" = "404" ] || fail "/api/inexistente no responde 404"
[ "$(body .type)" = "urn:docintel:problem:not-found" ] || fail "/api/inexistente no tiene el type not-found"
ok "puerto publicado en 127.0.0.1:${PORT} y 404 not-found"

# Spec: local-deployment / Requirement: Imagen del backend / Scenario: Tesseract y usuario en el contenedor
LANGS="$(compose exec -T backend tesseract --list-langs 2>&1 || true)"
grep -qx spa <<< "$LANGS" || fail "tesseract no tiene el idioma spa"
[ "$(compose exec -T backend id -u)" != "0" ] || fail "el backend se ejecuta como root"
ok "tesseract con spa y usuario no root"

# Spec: local-deployment / Requirement: Prueba de humo sin LLM real / Scenario: Fichero que no es PDF en la demo
printf 'PK\003\004' > "$WORK_DIR/no-pdf.zip"
head -c 100 /dev/zero >> "$WORK_DIR/no-pdf.zip"
[ "$(post_file "$WORK_DIR/no-pdf.zip")" = "422" ] || fail "un fichero que no es PDF no responde 422"
[ "$(body .type)" = "urn:docintel:problem:file-not-a-pdf" ] || fail "el 422 no es file-not-a-pdf"
ok "fichero que no es PDF: 422 file-not-a-pdf"

# Spec: local-deployment / Requirement: Clave del LLM en tiempo de ejecución / Scenario: Demo sin clave
[ "$(post_file "$SMOKE_DIR/factura.pdf")" = "503" ] || fail "factura.pdf sin clave no responde 503"
[ "$(body .type)" = "urn:docintel:problem:llm-not-configured" ] || fail "el 503 no es llm-not-configured"
ok "factura.pdf sin clave: 503 llm-not-configured"

# Spec: local-deployment / Requirement: Datos de la demo tras reiniciar / Scenario: Documento sin texto tras recrear los contenedores
[ "$(post_file "$SMOKE_DIR/blanco.pdf")" = "201" ] || fail "blanco.pdf no responde 201"
DOC_ID="$(body .id)"
[ "$(body .outcome)" = "NO_TEXT" ] || fail "blanco.pdf no tiene outcome NO_TEXT"
[ "$(body '.llm.calls | length')" = "0" ] || fail "blanco.pdf tiene llamadas al LLM"
ok "blanco.pdf: 201 NO_TEXT sin llamadas, id=${DOC_ID}"

# Spec: local-deployment / Requirement: Revisión en la prueba de humo / Scenario: Rechazo de un documento en blanco
[ "$(get_path '/api/documents?reviewStatus=PENDING')" = "200" ] || fail "la lista de pendientes no responde 200"
[ "$(body "[.items[] | select(.id == \"${DOC_ID}\")] | length")" = "1" ] || fail "blanco.pdf no está entre los pendientes"
[ "$(curl -s -o "$WORK_DIR/content.pdf" -w '%{http_code}' "$BASE_URL/api/documents/${DOC_ID}/content")" = "200" ] \
    || fail "la descarga del PDF no responde 200"
cmp -s "$WORK_DIR/content.pdf" "$SMOKE_DIR/blanco.pdf" || fail "el PDF descargado no es igual a blanco.pdf"
REJECTION='{"version": 0, "reviewer": "Prueba de humo", "reason": "Página en blanco"}'
[ "$(post_json "/api/documents/${DOC_ID}/review/rejection" "$REJECTION")" = "200" ] || fail "el rechazo no responde 200"
[ "$(body .review.status)" = "REJECTED" ] || fail "el documento rechazado no está en REJECTED"
ok "documento pendiente en la lista, PDF idéntico y rechazo guardado"

# Spec: local-deployment / Requirement: Flujo de eventos en la prueba de humo / Scenario: Flujo sin clave y flujo de un duplicado
# Antes de recrear los contenedores: factura.pdf solo se envía a aquel en el que se ha comprobado que la clave está vacía.
[ "$(post_stream "$SMOKE_DIR/factura.pdf")" = "200" ] || fail "el flujo de factura.pdf no responde 200"
[ "$(events)" = "step step error" ] || fail "el flujo de factura.pdf no tiene exactamente step, step y error"
[ "$(event_data '.[0].step')" = "PDF_READING" ] || fail "el primer paso de factura.pdf no es PDF_READING"
[ "$(event_data '.[1].step')" = "CLASSIFICATION" ] || fail "el segundo paso de factura.pdf no es CLASSIFICATION"
[ "$(event_data '.[1].model')" = "claude-haiku-5-5" ] || fail "el modelo de CLASSIFICATION no es claude-haiku-5-5"
[ "$(event_data '.[2].status')" = "503" ] || fail "el error del flujo de factura.pdf no tiene status 503"
[ "$(event_data '.[2].type')" = "urn:docintel:problem:llm-not-configured" ] \
    || fail "el error del flujo de factura.pdf no es llm-not-configured"
[ "$(post_stream "$SMOKE_DIR/blanco.pdf")" = "200" ] || fail "el flujo de blanco.pdf no responde 200"
[ "$(events)" = "document" ] || fail "el flujo del duplicado no tiene un único evento document"
[ "$(event_data '.[0].created')" = "false" ] || fail "el flujo del duplicado no tiene created false"
[ "$(event_data '.[0].document.id')" = "$DOC_ID" ] || fail "el flujo del duplicado devuelve otro id"
ok "flujo de eventos: factura.pdf sin clave acaba en error 503 y blanco.pdf en su documento guardado"

echo "Recreando los contenedores (down sin -v y up -d)..."
compose down >/dev/null 2>&1 || fail "down ha fallado"
compose up -d >/dev/null 2>&1 || fail "up -d ha fallado"
wait_backend
[ "$(get_path "/api/documents/${DOC_ID}")" = "200" ] || fail "GET del documento tras reiniciar no responde 200"
[ "$(body .id)" = "$DOC_ID" ] || fail "GET devuelve otro id"
[ "$(body .outcome)" = "NO_TEXT" ] || fail "GET no tiene outcome NO_TEXT"
# Último paso de «Rechazo de un documento en blanco».
[ "$(body .review.status)" = "REJECTED" ] || fail "el rechazo no sobrevive a recrear los contenedores"
[ "$(body .review.version)" = "1" ] || fail "la versión de la revisión no es 1 tras recrear los contenedores"
[ "$(post_file "$SMOKE_DIR/blanco.pdf")" = "200" ] || fail "volver a subir blanco.pdf no responde 200"
[ "$(body .id)" = "$DOC_ID" ] || fail "el duplicado devuelve otro id"
ok "tras recrear los contenedores: GET 200 con el mismo id y el rechazo, y duplicado 200"

# Spec: local-deployment / Requirement: Secretos fuera del repositorio y de la imagen / Scenario: Imagen y logs sin secretos
IMAGE="$(compose images -q backend | head -1)"
[ -n "$IMAGE" ] || fail "no se encuentra la imagen del backend"
if docker image inspect --format '{{json .Config.Env}}' "$IMAGE" \
        | grep -Eq 'ANTHROPIC_API_KEY|POSTGRES_PASSWORD|SPRING_DATASOURCE_PASSWORD'; then
    fail "la configuración de la imagen declara una variable con secretos"
fi
docker history --no-trunc "$IMAGE" > "$WORK_DIR/history.txt"
compose logs --no-color backend > "$WORK_DIR/logs.txt" 2>&1
for file in "$WORK_DIR/history.txt" "$WORK_DIR/logs.txt"; do
    if grep -qF "$DB_PASSWORD" "$file" || grep -qF "sk-ant" "$file"; then
        fail "$(basename "$file") contiene la contraseña o una clave"
    fi
done
ok "ni la imagen, ni su historial, ni los logs contienen secretos"

echo "Prueba de humo superada"
