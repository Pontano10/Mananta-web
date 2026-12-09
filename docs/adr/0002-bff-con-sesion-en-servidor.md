# ADR-0002 · BFF con sesión en el servidor

**Estado:** Aceptada · **Fecha:** 2026-12-09

## Contexto
El frontend Angular necesita llamar a la API con la identidad del usuario. Guardar tokens OAuth en el
navegador los expone a XSS. La aplicación debe poder escalar a varias instancias.

## Decisión
- El backend actúa como **BFF**: es el cliente OIDC confidencial, guarda los tokens en la sesión del
  servidor y el navegador solo tiene una cookie `HttpOnly`, `Secure`, `SameSite=Lax`.
- La sesión se guarda en **PostgreSQL** (Spring Session JDBC), no en memoria.
- Frontend y API en el **mismo origen**; protección CSRF con token sincronizado (`XSRF-TOKEN`).
- Back-Channel Logout de auth-server cierra las sesiones de Mananta.

## Consecuencias
- Ningún token accesible desde JavaScript.
- Cualquier instancia del backend atiende cualquier petición (preparado para balanceador y ECS).
- Una consulta a BD por petición para cargar la sesión; aceptable a esta escala, y sustituible por
  Redis/ElastiCache si hiciera falta sin cambiar el código de negocio.
- Una futura aplicación móvil nativa necesitaría además un modo *resource server* con tokens propios
  (no previsto: se usará PWA).

## Alternativas descartadas
- **SPA con PKCE en el navegador:** tokens expuestos a XSS.
- **Sesión en memoria:** impide escalar horizontalmente.
