# S02 · Esqueleto del frontend

**Épica:** E0 · **Depende de:** — · **Estado:** hecho

## Objetivo
Un frontend Angular adaptable a móvil, preparado para traducciones, colores por entidad y
navegación según permisos, sobre el que se construirán todas las pantallas.

## Leer antes
CLAUDE.md §3 (frontend, idioma) y §5.5 · ESPECIFICACION §3 y §10 · ADR-0002.

## Alcance
- Incluye:
  - `frontend/` con Angular 22 (misma versión mayor que `portal-admin` de auth-server), componentes
    *standalone*, *signals*, rutas perezosas por funcionalidad, TypeScript estricto, ESLint y
    Prettier.
  - Librería de componentes: **Angular Material** (accesible y mantenida por el equipo de Angular),
    salvo que al empezar se justifique otra en `decisiones-por-defecto.md`.
  - Estructura: `core/` (servicios de sesión, interceptores, guardas), `shared/` (componentes y pipes
    comunes), `features/<modulo>/`, `layout/`.
  - Layout: barra superior con nombre y logotipo de la entidad, selector de entidad (inactivo hasta
    S05), menú lateral que en móvil es un cajón; contenido con estados vacío/carga/error.
  - i18n en español con `@ngx-translate` o el i18n de ejecución que se elija (debe permitir cambiar de
    idioma **sin recompilar**); ningún texto de interfaz fijo en plantillas.
  - Tema con variables CSS (`--color-primario`, `--color-secundario`) que más adelante rellenará la
    configuración de la entidad; contraste AA comprobado para los valores por defecto.
  - Interceptores: CSRF (cookie `XSRF-TOKEN` → cabecera `X-XSRF-TOKEN`), `withCredentials`, manejo
    de 401 (redirige a login) y 403 (página «sin permiso»), `ProblemDetail` → mensaje legible.
  - Páginas: inicio provisional, «sin permiso», «no encontrado», error genérico.
  - Proxy de desarrollo hacia el backend en el mismo origen (`proxy.conf.json`).
  - Pruebas unitarias con el ejecutor por defecto de Angular 22; `.github/workflows/frontend.yml` con
    lint, pruebas y build de producción. Versión de Node fijada en `.node-version`.
- No incluye: login real (S04), PWA (S46), pantallas de negocio.

## Diseño
- Rutas: `/` (inicio), `/portal/**` (hermano), `/gestion/**` (cargos), `/plataforma/**`
  (SuperAdmin), `/sin-permiso`, `**`.
- `SesionService` con un *signal* `yo` (usuario, entidad activa, permisos) que llenará `GET /api/yo`.
- Directiva `*siPermiso="'TESORERIA:VER'"` y guarda `permisoGuard` preparadas (se conectan en S14).

## Pruebas obligatorias
- Interceptor CSRF añade la cabecera en métodos no seguros y no en GET.
- 401 redirige a login; 403 lleva a «sin permiso».
- Prueba que falla si una plantilla contiene texto visible sin pasar por traducción (lint o script).

## Amenazas (STRIDE breve)
- Divulgación: tokens o datos en `localStorage` → prohibido; la sesión es la cookie HttpOnly.
- Manipulación: XSS → sin `innerHTML` sin sanear; CSP estricta (la aplica Nginx en S45).

## Hecho cuando
- `npm run lint`, `npm test` y `npm run build` verdes en CI.
- El layout funciona a 360 px y a 1440 px, con teclado y con lector de pantalla en la navegación.

## Resultado (2026-12-09)
- Angular 22.3 (TypeScript 6.0), Angular Material 22.3, `@ngx-translate` 18.1 (traducciones en
  `public/i18n/es.json`, leídas en ejecución: cambiar o añadir idioma no recompila), Vitest 5 y ESLint 10
  con las reglas de accesibilidad de plantillas de angular-eslint. Node 26.15 en `.node-version`.
- La directiva se llama `*mnSiPermiso` (prefijo `mn` obligatorio en los selectores). Permisos
  `MODULO:VER|EDITAR`; `EDITAR` incluye `VER`.
- CSRF con el soporte nativo de Angular (`withXsrfConfiguration`) y los nombres de Spring Security; un
  interceptor añade credenciales solo al mismo origen y otro convierte errores: 401 → login del BFF
  (`/oauth2/authorization/auth`), 403 → `/sin-permiso`, `ProblemDetail` → clave `errores.<codigo>`.
  La comprobación inicial de `/api/yo` no redirige: sin sesión, la parte pública se ve igual.
- Tema: variables `--color-primario`/`--color-secundario` (y su color de texto) que `TemaService`
  rellena; un color de entidad sin contraste AA se sustituye por el de Mananta. Fuentes del sistema
  y sin fuente de iconos externa (CSP de S45).
- Textos: `scripts/comprobar-textos.mjs` usa el analizador de plantillas de Angular; falla con texto
  visible fijo, atributos leídos (`alt`, `aria-label`…) con texto fijo, `[innerHTML]` o claves que no
  están en `es.json`. Forma parte de `npm run lint` y tiene sus propias pruebas.
- ESLint prohíbe `localStorage`/`sessionStorage` y `bypassSecurityTrust*` (amenazas de esta ficha).
- e2e con Playwright y axe-core sobre la build de producción: 360 px y 1440 px sin desplazamiento
  horizontal, cajón del menú con teclado (foco dentro, Escape lo cierra y devuelve el foco), «Saltar al
  contenido», `aria-current` en la página actual, títulos de página y 0 errores WCAG 2.2 AA de axe.
- Pruebas: 39 unitarias, 8 del script de textos y 5 e2e. La prueba de guardas encontró un error real
  (`inject()` después de `await`), corregido.
