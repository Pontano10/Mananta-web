# Configuración de Mananta en auth-server

`mananta.json` define la aplicación `MANANTA` con el formato de transferencia de auth-server
(`externo/auth-server/docs/TRANSFERENCIA_CONFIGURACION.md`). Es la **fuente de verdad** de cómo está
registrada Mananta en el servidor de identidad:

| Elemento | Para qué |
|---|---|
| Rol `superadmin` | SuperAdmin de Mananta (ADR-0001). Lo asigna a mano un superadministrador de auth-server. |
| Rol `hermano` | Acceso genérico a Mananta. Se da por invitación; los perfiles de cada entidad viven en Mananta. |
| Audiencia `MANANTA` | Tokens del login web. |
| Audiencia `auth-server-machine:MANANTA` | API de máquina (invitar, bloquear, consultar personas). |
| Cliente `mananta-web` | Login del BFF: código + PKCE, `offline_access`, cliente propio (sin pantalla de consentimiento). |
| Cliente `mananta-maquina` | `client_credentials` con `users.read`, `users.invite`, `users.block`, `users.sessions.revoke`. |
| Marca (`branding`) | Logo, colores (claro y oscuro), mensaje y pie de las pantallas de auth-server cuando se entra desde Mananta. Colores de `frontend/src/styles.scss`; logo, `frontend/public/favicon.svg` en PNG de 96 px (auth-server no admite SVG). |

`pantallas/` lleva el nombre y el logo para las pantallas de auth-server que no nacen de un login de Mananta
(aceptar una invitación, recuperar la contraseña). auth-server no permite cambiar ahí los colores. En producción se
monta igual: `pantallas/` en `/app/auth-ui` y `SPRING_WEB_RESOURCES_STATIC_LOCATIONS` como en `deploy/dev/compose.yaml`.

## Uso

- **Desarrollo:** `scripts/dev.sh` lo siembra automáticamente en el auth-server local
  (ver `docs/DESARROLLO.md`). Las URI de redirección son las de `localhost`.
- **Producción:** se importa desde el portal de auth-server (con confirmación reforzada) añadiendo las
  URI del dominio real. Los secretos de los clientes **no** viajan en el fichero: los genera
  auth-server al importar.

## Lo que no está en el fichero

- **Back-Channel Logout** y el **webhook de eventos de usuario**: auth-server exige HTTPS y una IP
  autorizada, así que no se activan en desarrollo. Se configuran en producción (S45, S09):
  - Back-Channel Logout del cliente `mananta-web`: `backchannelLogoutUri` =
    `https://<dominio>/api/integracion/auth/backchannel-logout` y
    `backchannelLogoutSessionRequired: true` (receptor hecho en S04). El operador de auth-server debe
    autorizar el origen y su IP en `oidc.backchannel.destinations`.
  - Webhook de eventos de usuario de la aplicación `MANANTA` (receptor hecho en S09): en el portal,
    Aplicación › Seguridad, activarlo con la URL `https://<dominio>/api/integracion/auth/eventos`.
    El secreto (`whsec_…`) se muestra **una sola vez**: va a `MANANTA_AUTH_WEBHOOK_SECRET`. Sin él,
    el receptor rechaza todos los avisos con `401`. Mismo requisito de origen e IP autorizados.
