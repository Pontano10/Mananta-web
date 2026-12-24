#!/usr/bin/env bash
# Prueba de humo del entorno de desarrollo (S03). Requiere el entorno levantado con scripts/dev.sh.
# Comprueba cada servicio y hace un inicio de sesión real con un usuario sintético:
#   authorize (PKCE) → login → código → /token, y la API de máquina de la aplicación MANANTA.
# Con --backend (y el backend arrancado en http://localhost:8080 con el perfil dev) entra y sale
# además a través del BFF de Mananta (S04): login → /api/yo → POST /api/salir.
# Sale con código distinto de 0 si alguna comprobación falla.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"
[ -f .env ] || { echo "ERROR: falta .env; ejecuta antes scripts/dev.sh" >&2; exit 1; }
COMPOSE=(docker compose --env-file .env -f deploy/dev/compose.yaml)
leer() { grep -E "^$1=" .env | tail -n1 | cut -d= -f2- || true; }
valor() { local v; v="$(leer "$1")"; echo "${v:-$2}"; }

AUTH="http://localhost:$(valor AUTH_PORT 9000)/auth-server"
S3="http://localhost:$(valor MANANTA_S3_PORT 8333)"
BUCKET="$(valor MANANTA_S3_BUCKET mananta)"
MAILPIT="http://localhost:$(valor MAILPIT_WEB_PORT 8025)"
REDIRECCION="http://localhost:8080/login/oauth2/code/auth"
USUARIO="mananta-hermano"
CLAVE="$(leer DEV_USERS_PASSWORD)"
SECRETO_WEB="$(leer MANANTA_AUTH_CLIENT_SECRET)"
SECRETO_MAQUINA="$(leer MANANTA_AUTH_MAQUINA_SECRET)"

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
fallos=0
ok() { echo "  ✔ $*"; }
ko() { echo "  ✘ $*" >&2; fallos=$((fallos + 1)); }
comprobar() { local desc="$1"; shift; if "$@"; then ok "$desc"; else ko "$desc"; fi; }
json() { # json fichero campo  → valor de un campo de primer nivel (sin depender de jq)
  sed -n "s/.*\"$2\"[[:space:]]*:[[:space:]]*\"\\([^\"]*\\)\".*/\\1/p" "$1" | head -n1
}

echo "PostgreSQL de Mananta"
comprobar "acepta conexiones" "${COMPOSE[@]}" exec -T mananta-db pg_isready -q -U mananta -d mananta

echo "S3 ($S3, bucket $BUCKET)"
S3_USER="$(leer MANANTA_S3_ACCESS_KEY):$(leer MANANTA_S3_SECRET_KEY)"
firma=(--aws-sigv4 "aws:amz:us-east-1:s3" --user "$S3_USER")
echo "prueba $(date +%s)" > "$TMP/objeto.txt"
comprobar "subida firmada" test "$(curl -s -o /dev/null -w '%{http_code}' "${firma[@]}" -T "$TMP/objeto.txt" "$S3/$BUCKET/comprobacion.txt")" = 200
comprobar "descarga firmada" sh -c "curl -fsS $(printf '%q ' "${firma[@]}") '$S3/$BUCKET/comprobacion.txt' | cmp -s - '$TMP/objeto.txt'"
comprobar "acceso anónimo denegado" test "$(curl -s -o /dev/null -w '%{http_code}' "$S3/$BUCKET/comprobacion.txt")" = 403
comprobar "borrado firmado" test "$(curl -s -o /dev/null -w '%{http_code}' "${firma[@]}" -X DELETE "$S3/$BUCKET/comprobacion.txt")" = 204

echo "Mailpit ($MAILPIT)"
comprobar "API disponible" curl -fsS -o /dev/null "$MAILPIT/api/v1/info"

echo "auth-server ($AUTH)"
curl -fsS "$AUTH/.well-known/openid-configuration" -o "$TMP/discovery.json" || { ko "discovery"; exit 1; }
comprobar "emisor correcto" test "$(json "$TMP/discovery.json" issuer)" = "$AUTH"

# Cliente de máquina: token y lectura de usuarios de MANANTA.
curl -fsS -u "mananta-maquina:$SECRETO_MAQUINA" -d grant_type=client_credentials -d scope=users.read \
  --data-urlencode "resource=auth-server-machine:MANANTA" "$AUTH/token" -o "$TMP/maquina.json" \
  || { ko "token de máquina (mananta-maquina)"; exit 1; }
TOKEN_MAQUINA="$(json "$TMP/maquina.json" access_token)"
comprobar "token de máquina (mananta-maquina)" test -n "$TOKEN_MAQUINA"
curl -fsS -H "Authorization: Bearer $TOKEN_MAQUINA" "$AUTH/provision/apps/MANANTA/users" -o "$TMP/usuarios.json" || ko "API de máquina: listar usuarios"
comprobar "la aplicación MANANTA tiene sus usuarios sintéticos" sh -c "grep -q mananta-hermano '$TMP/usuarios.json' && grep -q mananta-superadmin '$TMP/usuarios.json'"

# Cliente web: authorization code + PKCE con un usuario sintético.
VERIFICADOR="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"
RETO="$(printf '%s' "$VERIFICADOR" | openssl dgst -binary -sha256 | openssl base64 -A | tr '+/' '-_' | tr -d '=')"
ESTADO="$(od -An -N8 -tx1 /dev/urandom | tr -d ' \n')"
JAR="$TMP/cookies"
url="$AUTH/authorize?response_type=code&client_id=mananta-web&scope=openid%20profile%20email&state=$ESTADO&code_challenge=$RETO&code_challenge_method=S256&redirect_uri=$(printf '%s' "$REDIRECCION" | sed 's|:|%3A|g; s|/|%2F|g')"
siguiente() { # sigue redirecciones hasta salir de auth-server; deja la última URL en $url
  for _ in $(seq 1 10); do
    case "$url" in "$REDIRECCION"*) return 0 ;; esac
    case "$url" in /*) url="http://localhost:$(valor AUTH_PORT 9000)$url" ;; esac
    local destino
    destino="$(curl -sS -b "$JAR" -c "$JAR" -o "$TMP/pagina.html" -w '%{redirect_url}' "$url")"
    [ -n "$destino" ] || return 0
    url="$destino"
  done
}
resumen() { # dirección sin valores de parámetros (no se imprimen códigos ni transacciones), salvo error
  printf '%s' "$1" | sed -E 's/=[^&]*/=…/g; s/error=…/error/'
  printf '%s' "$1" | sed -n 's/.*[?&]error=\([^&]*\).*/ (error=\1)/p'
}
# Desde la dirección de autorización que hay en $url, inicia sesión en auth-server como $USUARIO
# (con segundo factor por correo si lo pide) y deja en $url la vuelta a la aplicación ($REDIRECCION).
entrar() {
  siguiente
  TRANSACCION="$(printf '%s' "$url" | sed -n 's/.*transaction_id=\([^&]*\).*/\1/p')"
  comprobar "authorize lleva al login (cliente mananta-web y redirección válidos)" test -n "$TRANSACCION"
  curl -sS -b "$JAR" -c "$JAR" -o /dev/null "$url"   # la página de login emite la cookie XSRF
  XSRF="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$JAR" | tail -n1)"
  [ -n "$XSRF" ] || echo "    · la página de login no ha emitido la cookie XSRF-TOKEN" >&2
  CORREO="$USUARIO@example.test"
  ultimo_correo() { # devuelve "ID asunto" del último correo recibido por $CORREO en Mailpit
    curl -fsS -G "$MAILPIT/api/v1/search" --data-urlencode "query=to:$CORREO" --data-urlencode limit=1 \
      | sed -n 's/.*"ID":"\([^"]*\)".*"Subject":"\([^"]*\)".*/\1 \2/p' | head -n1
  }
  correo_previo="$(ultimo_correo || true)"
  respuesta="$(curl -sS -b "$JAR" -c "$JAR" -o "$TMP/login.html" -w '%{http_code} %{redirect_url}' -H "Origin: http://localhost:$(valor AUTH_PORT 9000)" \
    --data-urlencode "username=$USUARIO" --data-urlencode "password=$CLAVE" \
    --data-urlencode "_csrf=$XSRF" --data-urlencode "transaction_id=$TRANSACCION" "$AUTH/login")"
  url="${respuesta#* }"
  tras_login="$url"
  siguiente
  # auth-server pide un segundo factor por correo cuando detecta riesgo (p. ej. un cliente
  # automatizado como curl). Se completa como lo haría una persona: con el código que llega a Mailpit.
  case "$url" in
    "$AUTH/mfa"*)
      codigo_correo=""
      for _ in $(seq 1 30); do
        actual="$(ultimo_correo || true)"
        if [ -n "$actual" ] && [ "$actual" != "$correo_previo" ]; then
          codigo_correo="$(printf '%s' "${actual#* }" | sed -n 's/^\([0-9]\{6\}\) .*/\1/p')"
          [ -n "$codigo_correo" ] && break
        fi
        sleep 1
      done
      comprobar "el código del segundo factor llega por correo a Mailpit" test -n "$codigo_correo"
      if [ -n "$codigo_correo" ]; then
        XSRF="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$JAR" | tail -n1)"
        url="$(curl -sS -b "$JAR" -c "$JAR" -o /dev/null -w '%{redirect_url}' -H "Origin: http://localhost:$(valor AUTH_PORT 9000)" \
          --data-urlencode "code=$codigo_correo" --data-urlencode "_csrf=$XSRF" \
          --data-urlencode "transaction_id=$TRANSACCION" "$AUTH/mfa/verify")"
        siguiente
      fi
      ;;
  esac
}
entrar
CODIGO="$(printf '%s' "$url" | sed -n 's/.*[?&]code=\([^&]*\).*/\1/p')"
comprobar "login de $USUARIO devuelve un código a la aplicación" test -n "$CODIGO"
if [ -z "$CODIGO" ]; then
  echo "    · POST /login → HTTP ${respuesta%% *}, redirige a: $(resumen "$tras_login")" >&2
  echo "    · última dirección: $(resumen "$url")" >&2
fi
comprobar "el estado vuelve intacto" sh -c "printf '%s' '$url' | grep -q 'state=$ESTADO'"
if [ -n "$CODIGO" ]; then
  curl -sS -u "mananta-web:$SECRETO_WEB" -d grant_type=authorization_code --data-urlencode "code=$CODIGO" \
    --data-urlencode "redirect_uri=$REDIRECCION" --data-urlencode "code_verifier=$VERIFICADOR" \
    "$AUTH/token" -o "$TMP/token.json"
  comprobar "el código se canjea por tokens (id_token incluido)" sh -c "grep -q '\"id_token\"' '$TMP/token.json'"
fi

if [ "${1:-}" = "--backend" ]; then
  BACKEND="http://localhost:8080"
  echo "Backend de Mananta ($BACKEND): entrar y salir por el BFF"
  # El navegador simulado guarda aparte las cookies de Mananta y las de auth-server (una sesión nueva
  # en auth-server: vuelve a pedir usuario y contraseña).
  NAV="$TMP/cookies-mananta"
  JAR="$TMP/cookies-auth-bff"
  url="$(curl -sS -b "$NAV" -c "$NAV" -o /dev/null -w '%{redirect_url}' "$BACKEND/oauth2/authorization/auth")"
  comprobar "el BFF manda a auth-server con PKCE" \
    sh -c "printf '%s' '$url' | grep -q '^$AUTH/authorize?.*code_challenge_method=S256'"
  entrar
  comprobar "auth-server devuelve el código al BFF" sh -c "printf '%s' '$url' | grep -q '^$REDIRECCION?.*code='"
  vuelta="$(curl -sS -b "$NAV" -c "$NAV" -o /dev/null -w '%{http_code} %{redirect_url}' "$url")"
  comprobar "el BFF abre la sesión y vuelve al inicio" test "$vuelta" = "302 $BACKEND/"
  comprobar "la cookie MANANTA_SESION es HttpOnly" grep -q '^#HttpOnly_localhost.*MANANTA_SESION' "$NAV"
  estado="$(curl -sS -b "$NAV" -c "$NAV" -o "$TMP/yo.json" -w '%{http_code}' "$BACKEND/api/yo")"
  comprobar "/api/yo devuelve la persona" sh -c "test '$estado' = 200 && grep -q '\"usuario\"' '$TMP/yo.json'"
  comprobar "/api/yo no lleva ningún token" sh -c "! grep -qiE 'token|eyJ' '$TMP/yo.json'"
  estado="$(curl -sS -b "$NAV" -c "$NAV" -o /dev/null -w '%{http_code}' "$BACKEND/api/plataforma/entidades")"
  comprobar "un hermano no entra en la API de plataforma (403)" test "$estado" = 403
  XSRF_MANANTA="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$NAV" | tail -n1)"
  estado="$(curl -sS -b "$NAV" -c "$NAV" -X POST -o /dev/null -w '%{http_code}' "$BACKEND/api/salir")"
  comprobar "salir sin token CSRF se rechaza (403)" test "$estado" = 403
  estado="$(curl -sS -b "$NAV" -c "$NAV" -X POST -H "X-XSRF-TOKEN: $XSRF_MANANTA" -o "$TMP/salir.json" \
    -w '%{http_code}' "$BACKEND/api/salir")"
  FIN_SESION="$(json "$TMP/discovery.json" end_session_endpoint)"
  comprobar "salir cierra la sesión y lleva al cierre de auth-server" \
    sh -c "test '$estado' = 200 && test -n '$FIN_SESION' && grep -q '\"url\":\"$FIN_SESION?' '$TMP/salir.json'"
  estado="$(curl -sS -b "$NAV" -c "$NAV" -o /dev/null -w '%{http_code}' "$BACKEND/api/yo")"
  comprobar "tras salir, /api/yo responde 401" test "$estado" = 401
fi

if [ "${1:-}" = "--backend" ]; then
  echo "Alta de entidad e invitación del Administrador (S08 y S09)"
  # entrar_bff USUARIO CLAVE COOKIES: login completo por el BFF (con segundo factor si lo pide).
  entrar_bff() {
    USUARIO="$1"; CLAVE="$2"; NAV="$3"; JAR="$TMP/cookies-auth-$1"
    url="$(curl -sS -b "$NAV" -c "$NAV" -o /dev/null -w '%{redirect_url}' "$BACKEND/oauth2/authorization/auth")"
    entrar
    vuelta="$(curl -sS -b "$NAV" -c "$NAV" -o /dev/null -w '%{http_code} %{redirect_url}' "$url")"
    comprobar "$USUARIO entra en Mananta" test "$vuelta" = "302 $BACKEND/"
  }
  # api COOKIES MÉTODO RUTA [JSON]: llamada a la API con el token CSRF; deja el cuerpo en $TMP/api.json.
  api() {
    curl -sS -b "$1" -c "$1" -o /dev/null "$BACKEND/api/yo"
    local xsrf; xsrf="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$1" | tail -n1)"
    # El cuerpo va por la entrada estándar: en Windows (Git Bash) curl estropea las tildes de los argumentos.
    printf '%s' "${4:-}" | curl -sS -b "$1" -c "$1" -X "$2" -H "X-XSRF-TOKEN: $xsrf" -H 'Content-Type: application/json' \
      ${4:+--data-binary @-} -o "$TMP/api.json" -w '%{http_code}' "$BACKEND$3"
  }
  SA="$TMP/cookies-superadmin"
  entrar_bff mananta-superadmin "$(leer DEV_USERS_PASSWORD)" "$SA"
  marca="$(date +%s)"
  estado="$(api "$SA" POST /api/plataforma/entidades \
    "{\"tipo\":\"COFRADIA\",\"datos\":{\"nombre\":\"Cofradía de comprobación $marca\"}}")"
  ENTIDAD="$(grep -o '"id":"[^"]*"' "$TMP/api.json" | head -n1 | cut -d'"' -f4)"   # el primero es el de la entidad
  comprobar "el SuperAdmin da de alta una cofradía (201)" sh -c "test '$estado' = 201 && test -n '$ENTIDAD'"
  estado="$(api "$SA" POST "/api/plataforma/entidades/$ENTIDAD/estado" '{"estado":"ACTIVA","motivo":"Comprobación"}')"
  comprobar "la pasa a activa" sh -c "test '$estado' = 200 && grep -q '\"estado\":\"ACTIVA\"' '$TMP/api.json'"
  ADMIN="admin-$marca"
  estado="$(api "$SA" POST "/api/plataforma/entidades/$ENTIDAD/invitaciones" "{\"email\":\"$ADMIN@example.test\"}")"
  comprobar "invita al Administrador y auth-server acepta el envío" \
    sh -c "test '$estado' = 201 && grep -q '\"envio\":\"ENVIADA\"' '$TMP/api.json'"
  enlace=""
  for _ in $(seq 1 30); do
    id="$(curl -fsS -G "$MAILPIT/api/v1/search" --data-urlencode "query=to:$ADMIN@example.test" \
      --data-urlencode limit=1 | sed -n 's/.*"ID":"\([^"]*\)".*/\1/p' | head -n1)"
    if [ -n "$id" ]; then
      enlace="$(curl -fsS "$MAILPIT/api/v1/message/$id" | grep -o 'http://[^" \\]*invitation.html#[A-Za-z0-9._-]*' | head -n1)"
      [ -n "$enlace" ] && break
    fi
    sleep 1
  done
  comprobar "el correo de invitación llega a Mailpit con su enlace" test -n "$enlace"
  # La persona abre el enlace y crea su cuenta, como haría la página invitation.html.
  JAR="$TMP/cookies-invitacion"; CLAVE_ADMIN="Dev-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')-A1!"
  curl -sS -b "$JAR" -c "$JAR" -o /dev/null "${enlace%%#*}"
  XSRF="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$JAR" | tail -n1)"
  estado="$(curl -sS -b "$JAR" -c "$JAR" -H "Origin: http://localhost:$(valor AUTH_PORT 9000)" -H 'Accept: application/json' \
    --data-urlencode "credential=${enlace#*#}" --data-urlencode "_csrf=$XSRF" --data-urlencode "username=$ADMIN" \
    --data-urlencode "newPwd=$CLAVE_ADMIN" --data-urlencode "confirmPwd=$CLAVE_ADMIN" \
    -o "$TMP/aceptar.json" -w '%{http_code}' "$AUTH/invitation/accept")"
  comprobar "la persona crea su cuenta desde el enlace" sh -c "test '$estado' = 200 && grep -q created '$TMP/aceptar.json'"
  AD="$TMP/cookies-admin"
  entrar_bff "$ADMIN" "$CLAVE_ADMIN" "$AD"
  estado="$(api "$AD" GET /api/yo)"
  comprobar "entra directamente en su entidad (correo verificado)" \
    sh -c "test '$estado' = 200 && grep -q '\"entidadActiva\":{\"id\":\"$ENTIDAD\"' '$TMP/api.json'"
  api "$SA" GET "/api/plataforma/entidades/$ENTIDAD/invitaciones" >/dev/null
  comprobar "la invitación queda aceptada" grep -q '"estado":"ACEPTADO"' "$TMP/api.json"
  api "$SA" POST "/api/plataforma/entidades/$ENTIDAD/estado" '{"estado":"SUSPENDIDA","motivo":"Comprobación"}' >/dev/null
  estado="$(api "$AD" GET /api/yo)"
  comprobar "al suspenderla, el Administrador deja de verla" sh -c "test '$estado' = 200 && grep -q '\"entidades\":\[\]' '$TMP/api.json'"
fi

echo
if [ "$fallos" -eq 0 ]; then echo "Entorno de desarrollo correcto."; else echo "$fallos comprobaciones fallidas." >&2; exit 1; fi
