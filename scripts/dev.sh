#!/usr/bin/env bash
# Levanta el entorno de desarrollo de Mananta web (S03): PostgreSQL, S3 (SeaweedFS), Mailpit y
# auth-server con la aplicación MANANTA sembrada. Ver docs/DESARROLLO.md.
#
#   scripts/dev.sh             levanta (o actualiza) el entorno y espera a que esté sano
#   scripts/dev.sh --parar     para los contenedores sin borrar datos
#   scripts/dev.sh --borrar    borra contenedores y volúmenes (bases, ficheros y siembra)
#
# La primera vez crea .env a partir de .env.example con credenciales aleatorias de desarrollo.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"
COMPOSE=(docker compose --env-file .env -f deploy/dev/compose.yaml)

error() { echo "ERROR: $*" >&2; exit 1; }

command -v docker >/dev/null || error "Falta Docker (https://docs.docker.com/get-docker/)."
docker compose version >/dev/null 2>&1 || error "Falta Docker Compose v2 ('docker compose')."
command -v git >/dev/null || error "Falta git."
command -v curl >/dev/null || error "Falta curl."

case "${1:-}" in
  --parar) "${COMPOSE[@]}" stop; exit 0 ;;
  --borrar) "${COMPOSE[@]}" down -v --remove-orphans; echo "Entorno borrado."; exit 0 ;;
  "") ;;
  *) error "Opción desconocida: $1 (usa --parar o --borrar)" ;;
esac

# 1. auth-server en el commit fijado por el submódulo.
if [ ! -f externo/auth-server/deploy/dev/semilla.mjs ]; then
  echo "Descargando auth-server (submódulo)..."
  git submodule update --init externo/auth-server
fi

# 2. .env con credenciales de desarrollo: solo se rellenan las que falten o estén vacías.
aleatorio() { od -An -N24 -tx1 /dev/urandom | tr -d ' \n'; }
[ -f .env ] || { cp .env.example .env; chmod 600 .env; echo "Creado .env a partir de .env.example."; }
asegurar() { # asegurar VARIABLE valor
  local actual
  actual="$(grep -E "^$1=" .env | tail -n1 | cut -d= -f2- || true)"
  [ -n "$actual" ] && return 0
  if grep -qE "^$1=" .env; then
    sed -i.bak "s|^$1=.*|$1=$2|" .env && rm -f .env.bak
  else
    printf '%s=%s\n' "$1" "$2" >> .env
  fi
}
asegurar MANANTA_DB_PASSWORD mananta-dev-only
asegurar AUTH_DB_PASSWORD "auth-$(aleatorio)"
asegurar MANANTA_S3_ACCESS_KEY "mananta-dev"
asegurar MANANTA_S3_SECRET_KEY "s3-$(aleatorio)"
clave32() { head -c 32 /dev/urandom | base64 | tr -d '\n'; }
asegurar MANANTA_CLAVES_CIFRADO "v1=$(clave32)"
asegurar MANANTA_CLAVE_CIFRADO_ACTIVA v1
asegurar MANANTA_CLAVE_HUELLA "$(clave32)"
asegurar DEV_USERS_PASSWORD "Dev-$(aleatorio)-A1!"
asegurar DEV_CLIENT_SECRET "dev-$(aleatorio)"
asegurar MANANTA_AUTH_CLIENT_SECRET "$(grep -E '^DEV_CLIENT_SECRET=' .env | tail -n1 | cut -d= -f2-)"
asegurar MANANTA_AUTH_MAQUINA_SECRET "$(grep -E '^DEV_CLIENT_SECRET=' .env | tail -n1 | cut -d= -f2-)"

leer() { grep -E "^$1=" .env | tail -n1 | cut -d= -f2- || true; }
AUTH_PORT="$(leer AUTH_PORT)"; AUTH_PORT="${AUTH_PORT:-9000}"

# 3. Arranque. auth-server se compila la primera vez (varios minutos).
# Docker Hub y Maven Central limitan las descargas anónimas (HTTP 429): se reintenta con espera.
reintentar() { # reintentar descripción comando...
  local desc="$1"; shift
  for intento in 1 2 3 4; do
    "$@" && return 0
    [ "$intento" -lt 4 ] || break
    echo "Falló $desc (intento $intento de 4); se reintenta en $((intento * 30)) s..." >&2
    sleep $((intento * 30))
  done
  error "$desc ha fallado 4 veces. Si es un 429, espera unos minutos o usa 'docker login'."
}
echo "Descargando imágenes y compilando auth-server..."
reintentar "la descarga de imágenes" "${COMPOSE[@]}" pull --quiet --ignore-buildable
reintentar "la compilación de auth-server" "${COMPOSE[@]}" build
echo "Levantando contenedores..."
"${COMPOSE[@]}" up -d --remove-orphans

# 4. Espera activa: siembra, bucket y auth-server respondiendo.
esperar() { # esperar descripción segundos comando...
  local desc="$1" limite="$2"; shift 2
  printf 'Esperando %s' "$desc"
  for _ in $(seq 1 "$limite"); do
    if "$@" >/dev/null 2>&1; then echo " listo"; return 0; fi
    printf '.'; sleep 1
  done
  echo; "${COMPOSE[@]}" ps -a; error "$desc no está listo tras ${limite}s (mira: docker compose -f deploy/dev/compose.yaml logs)."
}
terminado_bien() { [ "$(docker inspect -f '{{.State.Status}}:{{.State.ExitCode}}' "$("${COMPOSE[@]}" ps -aq "$1")")" = "exited:0" ]; }
sano() { [ "$(docker inspect -f '{{.State.Health.Status}}' "$("${COMPOSE[@]}" ps -q "$1")")" = "healthy" ]; }
esperar "a la base de Mananta" 120 sano mananta-db
esperar "al bucket S3" 180 terminado_bien s3-init
esperar "a la siembra de auth-server" 120 terminado_bien auth-seed
esperar "a la marca de Mananta en auth-server" 60 terminado_bien auth-marca
esperar "a auth-server" 300 curl -fsS "http://localhost:${AUTH_PORT}/auth-server/.well-known/openid-configuration"

cat <<TXT

Entorno de desarrollo listo:
  auth-server   http://localhost:${AUTH_PORT}/auth-server   (emisor OIDC)
  Mailpit       http://localhost:$(leer MAILPIT_WEB_PORT | grep . || echo 8025)          (correos enviados)
  S3            http://localhost:$(leer MANANTA_S3_PORT | grep . || echo 8333)          (bucket $(leer MANANTA_S3_BUCKET | grep . || echo mananta))
  PostgreSQL    localhost:$(leer MANANTA_DB_PORT | grep . || echo 5432)                 (base mananta, usuario mananta)

Usuarios sintéticos (contraseña: DEV_USERS_PASSWORD de .env):
TXT
"${COMPOSE[@]}" exec -T auth-server cat /seed/usuarios.txt 2>/dev/null | grep -v "^#" | sed 's/^/  /' || true
echo
echo "Comprobación completa: scripts/dev-comprobar.sh"
