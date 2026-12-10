# S04 · Login con auth-server (BFF)

**Épica:** E0 · **Depende de:** S01, S02, S03 · **Estado:** hecho (2026-12-10)

## Objetivo
Que una persona entre en Mananta con su cuenta de auth-server y salga de forma segura, sin que ningún
token llegue al navegador.

## Leer antes
ADR-0001, ADR-0002 · ARQUITECTURA §3 y §7 · auth-server: `docs/OIDC_CONFIGURATION.md`,
`docs/BACKCHANNEL_LOGOUT.md`, `docs/SESSION_SECURITY.md`.

## Alcance
- Incluye:
  - `spring-boot-starter-oauth2-client`: registro `auth` con `issuer-uri` por entorno, código +
    PKCE, scopes `openid profile email offline_access`.
  - Spring Session JDBC (tablas por migración Flyway, no autogeneradas): sesión de 8 h deslizante,
    cookie `MANANTA_SESION` `HttpOnly`, `Secure` (salvo `dev`), `SameSite=Lax`, ruta `/`.
  - Rotación del identificador de sesión al entrar (fijación de sesión).
  - CSRF con `CookieCsrfTokenRepository` (cookie `XSRF-TOKEN` legible por Angular) y
    `CsrfTokenRequestAttributeHandler` compatible con SPA.
  - Migración: tabla `usuario` (`id`, `sub` único, `email`, `nombre`, `creado`, `ultimo_acceso`,
    `estado`). Se crea o actualiza en cada login.
  - `GET /api/yo`: usuario, `superAdmin` (rol `superadmin` de la aplicación `MANANTA` en el token) y,
    a partir de S05, entidades y entidad activa.
  - `POST /api/salir`: invalida la sesión local y redirige al `end_session_endpoint` de auth-server.
  - `POST /api/integracion/auth/backchannel-logout`: valida el `logout_token` (firma, `iss`, `aud`,
    `events`, `jti` no repetido) e invalida las sesiones de ese `sid`/`sub`.
  - Frontend: botón «Entrar» → `/oauth2/authorization/auth`; `SesionService` carga `/api/yo` al
    arrancar; menú de usuario con «Salir».
- No incluye: entidades y membresías (S05), invitaciones (S09).

## Pruebas obligatorias
- Flujo de login completo contra un servidor OIDC simulado (o auth-server en Testcontainers si es
  viable) que crea el `usuario`.
- `/api/yo` sin sesión → 401; con sesión → datos sin ningún token.
- POST sin token CSRF → 403.
- Sesión caducada → 401 y el frontend vuelve a pedir login.
- Back-Channel Logout con token válido cierra la sesión; con firma, audiencia o `jti` repetido → 400.
- El identificador de sesión cambia tras el login.

## Amenazas (STRIDE breve)
- Suplantación: robo de cookie → `HttpOnly`, `Secure`, `SameSite`, rotación y caducidad.
- Manipulación: CSRF → token sincronizado en todos los métodos no seguros.
- Repudio: login y logout auditados (la auditoría completa llega en S06; aquí, log estructurado).
- Divulgación: tokens en el navegador o en logs → nunca se devuelven ni se registran.

## Hecho cuando
- En el entorno de S03, una persona entra, ve su nombre y sale; al salir de auth-server desde otra
  aplicación, la sesión de Mananta también se cierra.
