#!/usr/bin/env bash
# Pruebas de la web con navegador, contra las imágenes de la demo y un Anthropic falso (add-web-ui, decisión 10 del diseño).
#
# - Usa su propio proyecto (docintel-e2e, con su propio volumen), su propio fichero de entorno temporal y su propio puerto,
#   el 28081: nunca lee el .env del usuario ni toca los datos de su demo, que puede estar en marcha.
# - Nunca llama al LLM real: frontend/e2e/compose.e2e.yaml pone una clave falsa y la URL del servidor falso, en una red sin
#   salida a Internet. Antes de enviar ningún PDF se comprueban las tres cosas dentro del contenedor del backend.
# - Lo borra todo (down -v, imágenes propias y fichero temporal) al terminar, también si falla o se interrumpe.
#
# Uso, desde cualquier sitio y con Docker en marcha: scripts/e2e.sh [argumentos de playwright test]
# Con --grep @capturas no prueba nada: guarda capturas de todas las pantallas en frontend/e2e/capturas/, fuera de git.
# Requisitos: Docker con Compose v2, curl, Node 26 y, una vez, en frontend/: npm ci && npx playwright install chromium firefox
set -euo pipefail

cd "$(dirname "$0")/.."

# Salida y errores originales, como en smoke-compose.sh: el trap puede heredar las redirecciones de otra orden.
exec 3>&1 4>&2

PORT=28081
# E2E_COMPOSE solo la cambia scripts/e2e-selftest.sh, para probar que las comprobaciones previas abortan.
E2E_COMPOSE="${E2E_COMPOSE:-frontend/e2e/compose.e2e.yaml}"

# Clave ficticia en el shell, en lugar de la que hubiera: no tiene que llegar al contenedor.
export ANTHROPIC_API_KEY=sk-ant-ficticia-0000

TMP_ENV="$(mktemp)"
{
    echo "POSTGRES_DB=docintel"
    echo "POSTGRES_USER=docintel"
    echo "POSTGRES_PASSWORD=$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')"
} > "$TMP_ENV"

# Todas las órdenes de Compose pasan por aquí, siempre con el proyecto y el fichero de entorno propios.
compose() {
    docker compose -p docintel-e2e --env-file "$TMP_ENV" -f compose.yaml -f "$E2E_COMPOSE" "$@"
}

# Spec: local-deployment / Requirement: Entorno de extremo a extremo sin LLM real / Scenario: Limpieza del entorno
CLEANED=0
cleanup() {
    if [ "$CLEANED" = 1 ]; then
        return
    fi
    CLEANED=1
    echo "Limpieza: down -v del proyecto docintel-e2e" >&3
    compose down -v --rmi local --remove-orphans >/dev/null 2>&1 || true
    rm -f "$TMP_ENV"
}
trap cleanup EXIT
trap 'echo "Interrumpida" >&4; cleanup; exit 130' INT TERM

fail() {
    echo "FALLO: $*" >&2
    exit 1
}

# Node instalado con nvm solo está en el PATH de las shells interactivas.
if ! command -v npx >/dev/null 2>&1 && [ -s "${NVM_DIR:-$HOME/.nvm}/nvm.sh" ]; then
    set +eu
    . "${NVM_DIR:-$HOME/.nvm}/nvm.sh"
    set -eu
fi
command -v npx >/dev/null 2>&1 || fail "no se encuentra Node"
[ -d frontend/node_modules ] || fail "faltan las dependencias: ejecuta npm ci en frontend/"

# Restos de una ejecución anterior.
compose down -v --remove-orphans >/dev/null 2>&1 || true

if (exec 3<>"/dev/tcp/127.0.0.1/${PORT}") 2>/dev/null; then
    fail "el puerto 127.0.0.1:${PORT} está ocupado; para lo que lo use y vuelve a lanzar la prueba"
fi

echo "Arrancando la demo con el LLM falso (up --build -d)..."
compose up --build -d --quiet-pull >/dev/null 2>&1 || fail "up --build -d ha fallado"
DEADLINE=$((SECONDS + 120))
until [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:${PORT}/api/documents" || true)" = "200" ]; do
    if [ "$SECONDS" -ge "$DEADLINE" ]; then
        compose logs backend web | tail -40 >&2 || true
        fail "la web no responde en 120 s"
    fi
    sleep 1
done

# Spec: local-deployment / Requirement: Entorno de extremo a extremo sin LLM real / Scenario: Barreras contra el gasto
# Salvaguarda de coste: si algo no es lo que se espera, se aborta sin enviar ningún PDF y sin imprimir la clave.
compose exec -T backend sh -c 'test "$ANTHROPIC_API_KEY" = sk-ant-falsa-e2e' \
    || fail "la clave del backend no es la falsa: se aborta antes de enviar ningún PDF"
IDENTITY="$(compose exec -T backend sh -c 'curl -s -m 5 "$DOCINTEL_EXTRACTION_CLAUDE_BASEURL/identidad"' || true)"
[ "$IDENTITY" = docintel-llm-falso ] \
    || fail "el proveedor del backend no es el LLM falso: se aborta antes de enviar ningún PDF"
# La misma orden contra la base de datos tiene que funcionar: si no, que falle contra Internet no diría nada.
can_connect() {
    compose exec -T backend timeout 5 bash -c "exec 3<>/dev/tcp/$1/$2" >/dev/null 2>&1
}
can_connect postgres 5432 || fail "no se puede comprobar la salida a Internet del backend"
if can_connect 1.1.1.1 443; then
    fail "el backend tiene salida a Internet: se aborta antes de enviar ningún PDF"
fi
echo "OK: clave falsa, LLM falso y sin salida a Internet"

echo "Ejecutando Playwright..."
(cd frontend && npx playwright test -c e2e "$@")
