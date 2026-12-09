#!/usr/bin/env bash
# Comprueba las salvaguardas de scripts/e2e.sh, que no se pueden probar desde dentro: que aborta si la clave del backend no
# es la falsa y que lo borra todo al terminar y al interrumpirla. Nunca llama al LLM real ni toca la demo del usuario.
#
# Uso, con los mismos requisitos que scripts/e2e.sh: scripts/e2e-selftest.sh
set -euo pipefail

cd "$(dirname "$0")/.."

WORK_DIR="$(mktemp -d)"
trap 'rm -f "$WORK_DIR"/*; rmdir "$WORK_DIR"' EXIT

fail() {
    echo "FALLO: $*" >&2
    cat "$WORK_DIR/out.txt" >&2 || true
    exit 1
}

containers() {
    docker ps -q "$@" --filter label=com.docker.compose.project=docintel-e2e
}

assert_clean() {
    [ -z "$(containers -a)" ] || fail "quedan contenedores de docintel-e2e $1"
    [ -z "$(docker volume ls -q --filter label=com.docker.compose.project=docintel-e2e)" ] \
        || fail "quedan volúmenes de docintel-e2e $1"
}

# Spec: local-deployment / Requirement: Entorno de extremo a extremo sin LLM real / Scenario: Barreras contra el gasto
sed 's/ANTHROPIC_API_KEY: "sk-ant-falsa-e2e"/ANTHROPIC_API_KEY: "otra"/' frontend/e2e/compose.e2e.yaml > "$WORK_DIR/otra.yaml"
grep -q '"otra"' "$WORK_DIR/otra.yaml" || fail "no se ha podido cambiar la clave de compose.e2e.yaml"
if E2E_COMPOSE="$WORK_DIR/otra.yaml" scripts/e2e.sh > "$WORK_DIR/out.txt" 2>&1; then
    fail "con otra clave, e2e.sh debería fallar"
fi
grep -q 'la clave del backend no es la falsa' "$WORK_DIR/out.txt" || fail "con otra clave, e2e.sh falla por otro motivo"
if grep -q 'Ejecutando Playwright' "$WORK_DIR/out.txt"; then
    fail "con otra clave, e2e.sh ha llegado a ejecutar Playwright"
fi
assert_clean "tras abortar"
echo "OK: con otra clave aborta antes de enviar ningún PDF"

# Spec: local-deployment / Requirement: Entorno de extremo a extremo sin LLM real / Scenario: Limpieza del entorno
# En su propio grupo y con SIGINT sin ignorar, para interrumpirla como Ctrl+C: en segundo plano, bash la ignora.
setsid env --default-signal=INT scripts/e2e.sh > "$WORK_DIR/out.txt" 2>&1 &
PID=$!
DEADLINE=$((SECONDS + 180))
until [ "$(containers | wc -l)" = 4 ]; do
    [ "$SECONDS" -lt "$DEADLINE" ] && kill -0 "$PID" 2>/dev/null || fail "e2e.sh no arranca los contenedores"
    sleep 0.2
done
kill -INT -- "-$PID"
STATUS=0
wait "$PID" || STATUS=$?
[ "$STATUS" = 130 ] || fail "interrumpida, e2e.sh termina con $STATUS y no con 130"
assert_clean "tras interrumpirla"
echo "OK: interrumpida con los contenedores en marcha, lo borra todo"

scripts/e2e.sh > "$WORK_DIR/out.txt" 2>&1 || fail "la ejecución completa ha fallado"
assert_clean "tras una ejecución completa"
echo "OK: tras una ejecución completa, lo borra todo"
