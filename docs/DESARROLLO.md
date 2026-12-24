# Guía de desarrollo

Cómo preparar un equipo para trabajar en Mananta web y levantar todo lo que la aplicación necesita.
Todo lo que se describe aquí es **solo para desarrollo local**: datos ficticios, HTTP y puertos abiertos
únicamente en `127.0.0.1`.

## Requisitos

| Herramienta | Versión | Para qué |
|---|---|---|
| Docker con Compose v2 | Docker Desktop 4.40+ o Engine 28+ | Bases de datos, S3, correo y auth-server |
| Git | 2.40+ | Código y el submódulo `externo/auth-server` |
| JDK | 25 (Temurin recomendado) | Backend (`backend/`, con el *wrapper* `./mvnw`) |
| Node.js | 26 (versión exacta en `frontend/.node-version`) | Frontend |
| curl y openssl | los del sistema | Scripts de arranque y comprobación |

En Windows, `scripts/dev.ps1` necesita PowerShell 7 (`pwsh`). La prueba de humo
(`scripts/dev-comprobar.sh`) se ejecuta con Git Bash o WSL.

## Arranque

```bash
git clone https://github.com/Pontano10/Mananta-web.git
cd Mananta-web
scripts/dev.sh
```

La primera vez, `scripts/dev.sh`:

1. descarga auth-server en `externo/auth-server`, en el commit fijado por el submódulo;
2. crea `.env` a partir de `.env.example`, con contraseñas y secretos aleatorios (`.env` no se sube a Git);
3. levanta los contenedores. **Compilar auth-server tarda varios minutos la primera vez**;
4. espera a que todo esté sano y muestra las direcciones y los usuarios.

Las siguientes veces solo arranca lo que esté parado. Con el entorno levantado, el backend:

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

La API queda en `http://localhost:8080` y su documentación en `http://localhost:8080/swagger-ui.html`.
El perfil `dev` lee el `.env` de la raíz, así que el backend ya tiene el secreto del cliente
`mananta-web` y se conecta al auth-server local sin exportar variables.

Y el frontend, en otra terminal:

```bash
cd frontend
npm ci
npm start
```

La aplicación queda en `http://localhost:4200`. El servidor de desarrollo reenvía `/api`, `/oauth2`,
`/login/oauth2` y `/logout` al backend (`frontend/proxy.conf.json`), así que la cookie de sesión es
del mismo origen, como en producción.

Antes de subir cambios del frontend, `npm run verificar` ejecuta lo mismo que la CI: formato, lint
(incluida la comprobación de textos sin traducir), pruebas, build de producción y las pruebas e2e del
layout. La primera vez, las e2e necesitan el navegador: `npx playwright install chromium`.

### Textos de la interfaz

Ningún texto visible va escrito en una plantilla: se usa una clave de `frontend/public/i18n/es.json`
con el pipe `translate` (`{{ 'inicio.titulo' | translate }}`, o `[attr.aria-label]="'layout.menu' | translate"`
en atributos). `npm run lint` falla si encuentra texto fijo o una clave que no existe en el fichero.

### Comprobar que todo funciona

```bash
scripts/dev-comprobar.sh
```

Comprueba PostgreSQL y S3 (subida, descarga, acceso anónimo denegado y borrado). También comprueba
Mailpit y el emisor OIDC. El cliente de máquina obtiene un token y lista los usuarios de `MANANTA`.
Por último, `mananta-hermano` inicia sesión de verdad: `authorize` con PKCE, después el login, el
código y el canje en `/token`. Como `curl` es un cliente automatizado, auth-server pide por riesgo un
segundo factor por correo. La prueba lo completa con el código que llega a Mailpit, así que también
comprueba que el correo de auth-server funciona. La CI ejecuta lo mismo desde un clon limpio (`.github/workflows/entorno-dev.yml`).

Con el backend arrancado (perfil `dev`), `scripts/dev-comprobar.sh --backend` hace además el login de
Mananta de extremo a extremo por el BFF: entra como `mananta-hermano`, comprueba la cookie
`MANANTA_SESION` y `/api/yo` (sin tokens), y sale con `POST /api/salir` (sin token CSRF debe dar 403).
Después recorre S08 y S09: el SuperAdmin da de alta una cofradía, la activa e invita a un
Administrador; el enlace del correo de Mailpit crea la cuenta, la persona entra directamente en su
entidad y, al suspenderla, deja de verla. Cada ejecución crea una cofradía nueva en la base local.
La CI también lo ejecuta.

## Qué se levanta

| Servicio | Dirección | Notas |
|---|---|---|
| PostgreSQL de Mananta | `localhost:5432`, base `mananta`, usuario `mananta` | Contraseña `MANANTA_DB_PASSWORD` de `.env` (la misma que usa el perfil `dev`) |
| S3 (SeaweedFS) | `http://localhost:8333`, bucket `mananta` | Claves `MANANTA_S3_ACCESS_KEY` y `MANANTA_S3_SECRET_KEY` |
| Mailpit | Web `http://localhost:8025`, SMTP `localhost:1025` | Recoge todos los correos; no envía nada fuera |
| auth-server | `http://localhost:9000/auth-server` | Emisor OIDC; aplicación `MANANTA` ya sembrada |

Los puertos se cambian en `.env` (`MANANTA_DB_PORT`, `MANANTA_S3_PORT`, `MAILPIT_WEB_PORT`,
`MAILPIT_SMTP_PORT`, `AUTH_PORT`) si alguno está ocupado.

## Usuarios y clientes de prueba

La siembra de auth-server parte de [`config/auth-server/mananta.json`](../config/auth-server/README.md):

| Usuario | Rol | Uso |
|---|---|---|
| `superadmin-dev` | Superadministrador de auth-server | Portal de administración de auth-server |
| `mananta-superadmin` | `superadmin` de Mananta | Administración de la plataforma (S05) |
| `mananta-hermano` | `hermano` | Persona socia de una entidad |

- Todos tienen el correo verificado `<usuario>@example.test`.
- La contraseña de todos es `DEV_USERS_PASSWORD` de `.env`.

| Cliente | Tipo | Secreto en `.env` |
|---|---|---|
| `mananta-web` | Código + PKCE, confidencial, propio (sin pantalla de consentimiento) | `MANANTA_AUTH_CLIENT_SECRET` |
| `mananta-maquina` | `client_credentials` para la API de máquina | `MANANTA_AUTH_MAQUINA_SECRET` |

auth-server solo muestra su pantalla de login dentro de un flujo `authorize` de una aplicación. Ese
flujo lo inicia el botón «Iniciar sesión» de Mananta (S04): con el backend y el frontend arrancados,
abre `http://localhost:4200`, pulsa «Iniciar sesión» y entra con un usuario sintético. Al volver verás
tu nombre en la barra; «Salir», en el menú de usuario, cierra la sesión en Mananta y en auth-server.

**Entidades de prueba.** Entra con `mananta-superadmin` y, en «Plataforma», da de alta una entidad
(S08). En su ficha, «Administrador de la entidad» envía la invitación (S09): el correo llega a Mailpit,
el enlace crea la cuenta en auth-server y, al entrar en Mananta con ella, la persona queda como
Administrador de esa entidad. El enlace caduca a los 7 días (igual que la invitación en Mananta).
`scripts/dev-comprobar.sh --backend` hace este recorrido entero de forma automática.

El portal de administración de auth-server (`apps/portal-admin` del submódulo) no forma parte de este
entorno.

## Ver correos y ficheros

- **Correos:** `http://localhost:8025`. Cada correo que envíen auth-server o Mananta aparece ahí.
  Mananta los deja en la cola (`correo_saliente`) y los envía cada 5 s en `dev`. Para ver uno con la
  marca de tu entidad activa, con sesión abierta y una entidad (desde S08):
  `POST /api/dev/correo-prueba` (con la cabecera `X-XSRF-TOKEN`); te llega a tu propio correo.
- **Ficheros:** el bucket se consulta con cualquier cliente S3, por ejemplo con la CLI de AWS:

  ```bash
  AWS_ACCESS_KEY_ID=<MANANTA_S3_ACCESS_KEY> AWS_SECRET_ACCESS_KEY=<MANANTA_S3_SECRET_KEY> \
    aws --endpoint-url http://localhost:8333 s3 ls s3://mananta/ --recursive
  ```

## Parar y empezar de cero

```bash
scripts/dev.sh --parar
```

```bash
scripts/dev.sh --borrar
```

- `--parar` detiene los contenedores y conserva los datos.
- `--borrar` elimina contenedores y volúmenes: bases de datos, ficheros y la siembra de auth-server.
  El siguiente `scripts/dev.sh` lo crea todo de nuevo con la misma `.env`.
- Para regenerar también las contraseñas, borra `.env` antes de volver a arrancar.

La siembra de auth-server solo se genera una vez. Si cambias `config/auth-server/mananta.json` o
actualizas el submódulo, usa `--borrar` para que se aplique. La excepción es la **marca** (`branding`: logo, colores,
mensaje y pie de las pantallas de acceso): el servicio `auth-marca` la aplica en cada `scripts/dev.sh`, sin borrar nada.

## Actualizar auth-server

auth-server se fija por commit en el submódulo. Para pasar a una versión nueva:

```bash
git -C externo/auth-server fetch origin
```

```bash
git -C externo/auth-server checkout <commit-o-etiqueta>
```

```bash
scripts/dev.sh --borrar && scripts/dev.sh && scripts/dev-comprobar.sh
```

Si todo pasa, sube el cambio del submódulo (`git add externo/auth-server`) en su propio commit.

## Limitaciones conocidas

- **Back-Channel Logout y webhook de eventos de usuario** no están en el entorno local: auth-server
  solo los envía por HTTPS a direcciones autorizadas. Se configuran con el despliegue (S45). El
  receptor de Mananta (`POST /api/integracion/auth/backchannel-logout`) ya existe y está probado con un
  auth-server simulado; en local, la sesión de Mananta se cierra con su propio «Salir».
- Los usuarios sintéticos comparten contraseña y los dos clientes comparten secreto: es una
  simplificación de la siembra de desarrollo. En producción cada secreto es distinto y obligatorio.

## Problemas frecuentes

| Síntoma | Solución |
|---|---|
| `port is already allocated` | Cambia el puerto en `.env` o para el servicio que lo ocupa. |
| `429 Too Many Requests` al descargar imágenes | Docker Hub limita descargas anónimas: `docker login` o espera unos minutos. |
| auth-server no arranca tras actualizar el submódulo | `scripts/dev.sh --borrar`: el esquema y la siembra solo se cargan al crear la base. |
| `Unable to establish loopback connection` en Windows | Pasa al lanzar Java desde una aplicación que aísla `AppData` (por ejemplo, la de Claude). `./mvnw` ya lo evita; si ejecutas el `.jar` o usas el IDE, añade `-Djdk.net.unixdomain.tmpdir=%USERPROFILE%` a la JVM. |
| El backend no conecta con PostgreSQL | Comprueba que `MANANTA_DB_PASSWORD` de `.env` coincide con `application-dev.yaml` (`mananta-dev-only`) o expórtala antes de arrancar. |
