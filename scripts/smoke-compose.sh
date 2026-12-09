#!/usr/bin/env bash
# Prueba de humo de la demo con Docker Compose: base de datos, API y web (add-persistence-docker, decisión 11 del diseño).
# La web con navegador y el procesado con un LLM falso se prueban en scripts/e2e.sh.
#
# - Usa su propio proyecto (docintel-smoke, con su propio volumen) y su propio fichero de entorno temporal: nunca lee
#   el .env del usuario ni toca los datos de su demo.
# - Publica sus propios puertos, el 18080 (API) y el 18081 (web) (scripts/smoke/compose.smoke.yaml): se puede lanzar con la
#   demo en marcha.
# - Arranca primero sin la web, como una demo anterior, y la añade con un documento ya guardado y rechazado.
# - Nunca llama al LLM real: exporta ANTHROPIC_API_KEY vacía (el shell tiene prioridad en la interpolación sobre el
#   fichero de entorno, que lleva una clave ficticia) y comprueba dentro del contenedor que la clave está vacía antes
#   de enviar ningún PDF. Si el forzado fallara, la clave ficticia daría un 401 gratuito, no un gasto.
# - Limpia (down -v y el fichero temporal) al empezar y al terminar, también si falla o se interrumpe. Al terminar borra
#   además las imágenes docintel-smoke-* que ha construido, y ninguna otra.
# - Sale con un código distinto de 0 si falla cualquier comprobación.
#
# Uso, desde cualquier sitio y con Docker en marcha: scripts/smoke-compose.sh
# Requisitos: Docker con Compose v2, curl, jq y openssl. Los puertos 18080 y 18081 de 127.0.0.1 deben estar libres.
set -euo pipefail

cd "$(dirname "$0")/.."

# Salida y errores originales en 3 y 4: el trap puede ejecutarse durante una orden con >/dev/null 2>&1 y heredar esas
# redirecciones, así que la limpieza y el aviso de interrupción escriben siempre en 3 y 4.
exec 3>&1 4>&2

PROJECT=docintel-smoke
# Spec: local-deployment / Requirement: Puerto propio de la prueba de humo / Scenario: Prueba de humo con la demo en marcha
# Todo el script usa estos puertos: con el 8080 y el 3000 ocupados termina igual y no toca a quien los usa.
PORT=18080
WEB_PORT=18081
BASE_URL="http://127.0.0.1:${PORT}"
WEB_URL="http://127.0.0.1:${WEB_PORT}"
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
    compose down -v --rmi local --remove-orphans >/dev/null 2>&1 || true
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

# Las peticiones van al backend o, con $WEB_URL como último argumento, a la web. Las cabeceras de la última respuesta quedan
# en headers.txt.

# POST multipart de un fichero; escribe el cuerpo en $WORK_DIR/body.json y devuelve el código HTTP.
post_file() {
    curl -s -D "$WORK_DIR/headers.txt" -o "$WORK_DIR/body.json" -w '%{http_code}' \
        -F "file=@$1;filename=$(basename "$1")" "${2:-$BASE_URL}/api/documents"
}

# POST de un JSON a una ruta; igual que post_file.
post_json() {
    curl -s -o "$WORK_DIR/body.json" -w '%{http_code}' -H 'Content-Type: application/json' -d "$2" "$BASE_URL$1"
}

# POST de un fichero pidiendo el flujo de eventos; deja los nombres en events.txt y los datos, uno por línea, en
# data.jsonl, y devuelve el código HTTP.
post_stream() {
    curl -s --max-time 60 -D "$WORK_DIR/headers.txt" -o "$WORK_DIR/stream.txt" -w '%{http_code}' \
        -H 'Accept: text/event-stream' -H 'Accept-Encoding: gzip' \
        -F "file=@$1;filename=$(basename "$1")" "${2:-$BASE_URL}/api/documents"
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
    curl -s -D "$WORK_DIR/headers.txt" -o "$WORK_DIR/body.json" -w '%{http_code}' "${2:-$BASE_URL}$1"
}

# GET a la web con otra cabecera Host; igual que get_path.
get_with_host() {
    curl -s -D "$WORK_DIR/headers.txt" -o "$WORK_DIR/body.json" -w '%{http_code}' -H "Host: $1" "$WEB_URL$2"
}

# Valor de una cabecera de la última respuesta, o nada si no está.
header() {
    tr -d '\r' < "$WORK_DIR/headers.txt" | sed -n "s/^$1: //Ip"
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

wait_web() {
    local deadline=$((SECONDS + 30))
    until [ "$(curl -s -o /dev/null -w '%{http_code}' "$WEB_URL/" || true)" = "200" ]; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            compose logs web | tail -40 >&2 || true
            fail "la web no responde en 30 s"
        fi
        sleep 1
    done
}

backend_ip() {
    docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(compose ps -q backend)"
}

# Salvaguarda de coste: factura.pdf solo se envía a un contenedor en el que se ha comprobado que la clave está vacía, así que
# se llama antes de cada envío, por si se ha recreado. Aborta sin imprimir la clave.
require_empty_key() {
    compose exec -T backend sh -c 'test -z "$ANTHROPIC_API_KEY"' \
        || fail "ANTHROPIC_API_KEY no está vacía dentro del contenedor: se aborta antes de enviar ningún PDF"
}

# Restos de una ejecución anterior.
compose down -v --remove-orphans >/dev/null 2>&1 || true

for port in "$PORT" "$WEB_PORT"; do
    if (exec 3<>"/dev/tcp/127.0.0.1/${port}") 2>/dev/null; then
        fail "el puerto 127.0.0.1:${port} está ocupado; para lo que lo use y vuelve a lanzar la prueba"
    fi
done

# Spec: local-deployment / Requirement: Servicio PostgreSQL / Scenario: Falta la contraseña de la base de datos
if env -u POSTGRES_PASSWORD POSTGRES_DB=docintel POSTGRES_USER=docintel docker compose -f compose.yaml --env-file /dev/null config >/dev/null 2>"$WORK_DIR/config.err"; then
    fail "compose config sin POSTGRES_PASSWORD debería fallar"
fi
grep -q POSTGRES_PASSWORD "$WORK_DIR/config.err" || fail "el error de compose config no nombra POSTGRES_PASSWORD"
ok "sin POSTGRES_PASSWORD, compose config falla y la nombra"

echo "Arrancando la demo sin la web (up --build -d postgres backend)..."
compose up --build -d --quiet-pull postgres backend >/dev/null 2>&1 || fail "up --build -d ha fallado"
wait_backend
ok "el backend responde"

# Spec: local-deployment / Requirement: Clave del LLM en tiempo de ejecución / Scenario: Clave de .env ignorada por la prueba de humo
require_empty_key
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
require_empty_key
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

# Spec: local-deployment / Requirement: Actualizar una demo sin web / Scenario: De la demo sin web a la demo con web
[ -z "$(compose ps -aq web)" ] || fail "la web no debería estar arrancada todavía"
echo "Añadiendo la web (up --build -d)..."
compose up --build -d --quiet-pull >/dev/null 2>&1 || fail "up --build -d con la web ha fallado"
wait_backend
wait_web
[ "$(compose port web 8080)" = "127.0.0.1:${WEB_PORT}" ] || fail "el puerto publicado no es 127.0.0.1:${WEB_PORT}"
[ "$(get_path "/api/documents/${DOC_ID}" "$WEB_URL")" = "200" ] || fail "GET del documento a través de la web no responde 200"
[ "$(body .id)" = "$DOC_ID" ] || fail "la web devuelve otro id"
[ "$(body .review.status)" = "REJECTED" ] || fail "el rechazo no se conserva al añadir la web"
ok "demo actualizada con la web en 127.0.0.1:${WEB_PORT}, con el documento y su rechazo"

# Spec: local-deployment / Requirement: Proxy de la API en el mismo origen / Scenario: Errores del backend a través de la web
[ "$(get_path /api/inexistente "$WEB_URL")" = "404" ] || fail "/api/inexistente a través de la web no responde 404"
[ "$(body .type)" = "urn:docintel:problem:not-found" ] || fail "/api/inexistente a través de la web no es not-found"
for size in 10485761 31457280; do
    printf '%%PDF-' > "$WORK_DIR/grande.pdf"
    truncate -s "$size" "$WORK_DIR/grande.pdf"
    [ "$(post_file "$WORK_DIR/grande.pdf" "$WEB_URL")" = "413" ] || fail "un PDF de ${size} bytes no responde 413"
    [ "$(header Content-Type)" = "application/problem+json" ] || fail "el 413 de ${size} bytes no es Problem Details"
    [ "$(body .type)" = "urn:docintel:problem:file-too-large" ] || fail "el 413 de ${size} bytes no es file-too-large"
done
ok "a través de la web: 404 not-found y 413 file-too-large del backend"

# Spec: local-deployment / Requirement: Proxy de la API en el mismo origen / Scenario: Flujo de eventos a través de la web
require_empty_key
[ "$(post_stream "$SMOKE_DIR/factura.pdf" "$WEB_URL")" = "200" ] || fail "el flujo a través de la web no responde 200"
[ "$(events)" = "step step error" ] || fail "el flujo a través de la web no tiene exactamente step, step y error"
[ "$(event_data '[.[0].step, .[1].step, (.[2].status | tostring)] | join(" ")')" = "PDF_READING CLASSIFICATION 503" ] \
    || fail "el flujo a través de la web no es PDF_READING, CLASSIFICATION y error 503"
[ "$(header Content-Type)" = "text/event-stream" ] || fail "el flujo a través de la web no es text/event-stream"
[ -z "$(header Content-Encoding)" ] || fail "el flujo a través de la web va comprimido"
ok "a través de la web: flujo de eventos sin cambios"

# Spec: local-deployment / Requirement: Peticiones de otras webs / Scenario: Nombre de host ajeno
for path in / /api/documents; do
    [ "$(get_with_host "malo.example:${WEB_PORT}" "$path")" = "403" ] || fail "${path} con un host ajeno no responde 403"
    if grep -q '"items"' "$WORK_DIR/body.json"; then
        fail "${path} con un host ajeno devuelve la lista"
    fi
    for host in localhost 127.0.0.1; do
        [ "$(get_with_host "${host}:${WEB_PORT}" "$path")" = "200" ] || fail "${path} con el host ${host} no responde 200"
    done
done
ok "la web solo responde a localhost y 127.0.0.1"

# Spec: local-deployment / Requirement: Peticiones de otras webs / Scenario: Envío desde otra página
# Una cabecera sin valor («Sec-Fetch-Site:») es, para curl, no enviarla.
for expected in "403 Sec-Fetch-Site: cross-site" "200 Sec-Fetch-Site: same-origin" "200 Sec-Fetch-Site:"; do
    [ "$(curl -s -o /dev/null -w '%{http_code}' -H "${expected#* }" \
        -F "file=@$SMOKE_DIR/blanco.pdf;filename=blanco.pdf" "$WEB_URL/api/documents")" = "${expected%% *}" ] \
        || fail "un envío con «${expected#* }» no responde ${expected%% *}"
done
ok "un envío desde otra página da 403"

# Spec: local-deployment / Requirement: Rutas y caché de la web / Scenario: Páginas y ficheros
[ "$(get_path / "$WEB_URL")" = "200" ] || fail "/ no responde 200"
[ "$(header Cache-Control)" = "no-cache" ] || fail "/ no lleva Cache-Control no-cache"
cp "$WORK_DIR/body.json" "$WORK_DIR/index.html"
grep -q '<div id="root">' "$WORK_DIR/index.html" || fail "/ no es la web"
[ "$(get_path /documents/abc "$WEB_URL")" = "200" ] || fail "/documents/abc no responde 200"
[ "$(header Cache-Control)" = "no-cache" ] || fail "/documents/abc no lleva Cache-Control no-cache"
cmp -s "$WORK_DIR/body.json" "$WORK_DIR/index.html" || fail "/documents/abc no responde el mismo HTML que /"
ASSET="$(grep -o '/assets/[^"]*' "$WORK_DIR/index.html" | head -1)"
[ -n "$ASSET" ] || fail "index.html no nombra ningún fichero de /assets/"
[ "$(get_path "$ASSET" "$WEB_URL")" = "200" ] || fail "${ASSET} no responde 200"
[[ "$(header Cache-Control)" == *max-age=31536000*immutable* ]] || fail "${ASSET} no lleva una caché de un año"
for path in /boot.js /pdfjs/standard_fonts/LiberationSans-Regular.ttf; do
    [ "$(get_path "$path" "$WEB_URL")" = "200" ] || fail "${path} no responde 200"
    [ "$(header Cache-Control)" = "no-cache" ] || fail "${path} no lleva Cache-Control no-cache"
    ! cmp -s "$WORK_DIR/body.json" "$WORK_DIR/index.html" || fail "${path} responde index.html"
done
for path in /assets/no-existe.js /pdfjs/no-existe.js; do
    [ "$(get_path "$path" "$WEB_URL")" = "404" ] || fail "${path} no responde 404"
done
ok "rutas de la web, caché y ficheros que no existen"

# Spec: local-deployment / Requirement: Cabeceras de seguridad de la web / Scenario: Cabeceras de cada tipo de respuesta
get_path / "$WEB_URL" >/dev/null
CSP="$(header Content-Security-Policy)"
for directive in "default-src 'none'" "script-src 'self'" "style-src 'self'" "frame-ancestors 'none'"; do
    [[ "$CSP" == *"$directive"* ]] || fail "la CSP no contiene ${directive}"
done
[[ "$CSP" != *unsafe* && "$CSP" != *http* ]] || fail "la CSP permite unsafe u otro origen"
for target in "127.0.0.1 /" "127.0.0.1 /documents/abc" "127.0.0.1 $ASSET" "127.0.0.1 /boot.js" \
        "127.0.0.1 /assets/no-existe.js" "malo.example /"; do
    get_with_host "${target% *}" "${target#* }" >/dev/null
    [ "$(header X-Content-Type-Options)" = "nosniff" ] || fail "${target}: falta nosniff"
    [ "$(header Referrer-Policy)" = "no-referrer" ] || fail "${target}: falta Referrer-Policy"
    [ "$(header Cross-Origin-Opener-Policy)" = "same-origin" ] || fail "${target}: falta Cross-Origin-Opener-Policy"
    [ -n "$(header Permissions-Policy)" ] || fail "${target}: falta Permissions-Policy"
    [ "$(header Content-Security-Policy)" = "$CSP" ] || fail "${target}: la CSP no es la misma"
done
ok "cabeceras de seguridad en todas las respuestas de la web"

# Spec: local-deployment / Requirement: Web sin secretos / Scenario: Imagen y ficheros servidos
WEB_IMAGE="$(compose images -q web | head -1)"
[ -n "$WEB_IMAGE" ] || fail "no se encuentra la imagen de la web"
compose exec -T web env > "$WORK_DIR/web-env.txt"
if grep -Eq 'ANTHROPIC_API_KEY|POSTGRES_PASSWORD' "$WORK_DIR/web-env.txt"; then
    fail "el entorno de la web tiene una variable con secretos"
fi
docker history --no-trunc "$WEB_IMAGE" > "$WORK_DIR/web-history.txt"
compose exec -T web tar -cf - -C /usr/share/nginx/html . > "$WORK_DIR/web-files.tar"
grep -qaF '<div id="root">' "$WORK_DIR/web-files.tar" || fail "no se han podido leer los ficheros de la web"
for file in "$WORK_DIR/web-history.txt" "$WORK_DIR/web-files.tar"; do
    if grep -qaF "$DB_PASSWORD" "$file" || grep -qaF "sk-ant" "$file"; then
        fail "$(basename "$file") contiene la contraseña o una clave"
    fi
done
[ "$(compose exec -T web id -u)" != "0" ] || fail "la web se ejecuta como root"
ok "ni la imagen, ni el entorno, ni los ficheros de la web contienen secretos"

# Spec: local-deployment / Requirement: Flujo de eventos en la prueba de humo / Scenario: Flujo sin clave y flujo de un duplicado
require_empty_key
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

# Spec: local-deployment / Requirement: Proxy de la API en el mismo origen / Scenario: Backend recreado con la web en marcha
# Otro contenedor ocupa la IP que deja el backend: si no, Docker le daría la misma y la prueba no diría nada.
wait_web
[ "$(get_path "/api/documents/${DOC_ID}" "$WEB_URL")" = "200" ] || fail "la web no llega al backend antes de recrearlo"
WEB_CONTAINER="$(compose ps -q web)"
OLD_IP="$(backend_ip)"
echo "Recreando solo el backend, con otra IP..."
compose rm -sf backend >/dev/null 2>&1 || fail "no se puede borrar el contenedor del backend"
compose run -d --no-deps --entrypoint sleep postgres 300 >/dev/null 2>&1 || fail "no se puede ocupar la IP del backend"
compose up -d --no-deps backend >/dev/null 2>&1 || fail "no se puede recrear el backend"
[ "$(backend_ip)" != "$OLD_IP" ] || fail "el backend recreado tiene la misma IP"
DEADLINE=$((SECONDS + 120))
until [ "$(get_path "/api/documents/${DOC_ID}" "$WEB_URL")" = "200" ]; do
    [ "$SECONDS" -lt "$DEADLINE" ] || fail "la web no llega al backend recreado en 120 s"
    sleep 1
done
[ "$(body .id)" = "$DOC_ID" ] || fail "la web devuelve otro id con el backend recreado"
[ "$(compose ps -q web)" = "$WEB_CONTAINER" ] || fail "la web no es la misma que antes de recrear el backend"
ok "la web encuentra el backend recreado con otra IP"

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
