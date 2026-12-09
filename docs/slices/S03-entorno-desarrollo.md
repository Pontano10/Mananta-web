# S03 · Entorno de desarrollo

**Épica:** E0 · **Depende de:** S01 · **Estado:** hecho

## Objetivo
Levantar con un solo comando todo lo que Mananta necesita para desarrollar y probar: base de datos,
almacenamiento, correo y auth-server con la aplicación `MANANTA` ya configurada.

## Leer antes
ARQUITECTURA §3 · `Pontano10/auth-server`: `deploy/dev/compose.yml`, `docs/TRANSFERENCIA_CONFIGURACION.md`,
`docs/ADMINISTRACION_POR_MAQUINAS.md`, `docs/EVENTOS_DE_USUARIO.md`.

## Alcance
- Incluye:
  - `deploy/dev/compose.yaml`:
    - `mananta-db`: PostgreSQL 18 con volumen.
    - `s3`: SeaweedFS (compatible con S3) y creación del *bucket* `mananta` al arrancar (`s3-init`).
      MinIO ya no publica imágenes Docker; ver `decisiones-por-defecto.md`.
    - `mailpit` (SMTP de pruebas y web para ver los correos).
    - `auth-seed`, `auth-db` y `auth-server`: imagen construida desde `Pontano10/auth-server`, fijado
      por commit con el submódulo `externo/auth-server` (no `latest`), con usuarios sintéticos de
      desarrollo y SMTP hacia Mailpit.
  - `config/auth-server/mananta.json`: aplicación `MANANTA` exportada con el formato de transferencia de
    auth-server: cliente web `mananta-web` (código + PKCE, redirección
    `http://localhost:8080/login/oauth2/code/auth`, Back-Channel Logout), cliente de máquina
    `mananta-maquina` (`users.read`, `users.invite`, `users.block`, `users.sessions.revoke`), roles
    `superadmin` y `hermano`, y webhook de eventos de usuario. Los secretos **no** van en el fichero:
    se generan al importar y se guardan en `.env` local.
  - `scripts/dev.sh` (y `dev.ps1` para Windows): levanta el entorno, importa la configuración y
    muestra las URL.
  - `.env.example` con todas las variables, sin valores reales.
  - `docs/DESARROLLO.md`: requisitos (JDK 25, Node, Docker), arranque, usuarios de prueba, cómo ver
    correos y ficheros, cómo reiniciar desde cero.
- No incluye: despliegue en producción (S45).

## Pruebas obligatorias
- Prueba de humo del script: el entorno levanta y los *health checks* pasan.
- La configuración importada crea la aplicación y sus clientes (comprobación con la API de
  auth-server).

## Amenazas (STRIDE breve)
- Divulgación: contraseñas de desarrollo copiadas a producción → los valores de dev solo existen en
  `.env` local; producción exige variables obligatorias sin valor por defecto.

## Hecho cuando
- Desde un clon limpio, `scripts/dev.sh` deja todo funcionando y se puede entrar en auth-server con un
  usuario sintético.
- `docs/DESARROLLO.md` permite a otra persona hacerlo sin ayuda.

## Resultado (2026-12-09)
- Hecho como se describe, con tres ajustes:
  - SeaweedFS en lugar de MinIO.
  - auth-server fijado por submódulo y no por variable de `.env`: el commit queda en Git.
  - Back-Channel Logout y webhook **fuera** de `mananta.json`. auth-server exige HTTPS y una IP
    autorizada para ambos, y la siembra de desarrollo no traduce el webhook. Se configurarán con el
    despliegue (S45); S04 y S09 no dependen de ellos para funcionar en local.
- Los secretos no van en el fichero: `scripts/dev.sh` los genera en `.env` y la siembra los aplica.
- Prueba de humo: `scripts/dev-comprobar.sh`, que la CI (`entorno-dev.yml`) ejecuta desde un clon
  limpio. Incluye un login real de `mananta-hermano` con código + PKCE (con el segundo factor por
  correo que auth-server pide a los clientes automatizados, leído de Mailpit) y la API de máquina.
