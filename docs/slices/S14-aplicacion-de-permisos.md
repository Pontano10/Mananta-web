# S14 · Aplicación de permisos

**Épica:** E2 · **Depende de:** S12, S13 · **Estado:** pendiente

## Objetivo
Que ningún endpoint pueda llegar a producción sin declarar quién puede usarlo, y que la matriz de
permisos (S12) quede probada de forma automática perfil × endpoint, para que cada épica nueva herede
la protección sin tener que acordarse.

## Leer antes
ADR-0003, ADR-0004 · ARQUITECTURA §3 «Permisos» · fichas S12 y S13 · `InterceptorPermisos`,
`RequierePermiso`, `SoloSuperAdmin`, `SeguridadConfig`, `ArquitecturaTest`, `YoController` ·
frontend `core/sesion/guardas.ts`, `si-permiso.ts`, `layout/menu.ts`.

## Punto de partida (lo que ya existe)
- `@RequierePermiso(modulo, nivel)` y `@SoloSuperAdmin` existen y se aplican en los controladores de
  S08–S13. `GET /api/yo` ya devuelve los permisos efectivos (`MODULO:NIVEL`) y los módulos activos.
- En Angular ya existen `permisoGuard`, `moduloGuard`, `superAdminGuard`, la directiva
  `*mnSiPermiso` y un menú filtrado por permiso.
- **Hueco:** cuatro controladores no declaran nada (`YoController`, `BackchannelLogoutController`,
  `EventosAuthController`, `CorreoPruebaDevController`) y nada impide que un endpoint nuevo se olvide
  la anotación: hoy el interceptor lo deja pasar a cualquiera con sesión.

## Alcance
- Incluye:
  - **Dos anotaciones nuevas** para los endpoints que no dependen de la matriz, con motivo obligatorio:
    - `@SoloSesion(motivo)`: basta con estar identificado (p. ej. `/api/yo`, cambiar de entidad).
    - `@SinSesion(motivo)`: entra sin sesión porque se protege de otra forma (firma del webhook de
      auth-server, *logout* por canal trasero con token firmado).
  - **Toda** ruta de controlador lleva exactamente una de: `@RequierePermiso`, `@SoloSuperAdmin`,
    `@SoloSesion` o `@SinSesion` (en el método o en la clase).
  - **Prueba de arquitectura** (ArchUnit) que rompe la build si un método con `@*Mapping` en un
    `@RestController` no tiene declaración, o si tiene dos contradictorias.
  - **Cierre por defecto en ejecución** (segunda barrera): el interceptor responde `403 sin_permiso`
    (auditado) a cualquier ruta `/api/**` sin declaración, por si se cuela algo que ArchUnit no vea.
  - **Coherencia `@SinSesion` ↔ `SeguridadConfig`:** prueba que las rutas públicas de la seguridad son
    exactamente las marcadas `@SinSesion` (más salud y documentación).
  - **Matriz automática perfil × endpoint:** prueba que recorre *todas* las rutas registradas en Spring
    y, para cada una, comprueba:
    - con `@RequierePermiso(M, VER)`: sin permiso → `403`; con `M:VER` → no `403`;
    - con `@RequierePermiso(M, EDITAR)`: con `M:VER` → `403`; con `M:EDITAR` → no `403`;
    - con `@SoloSuperAdmin`: Administrador → `403`; SuperAdmin → no `403`;
    - con `@SoloSesion`: sin sesión → `401`;
    - sin entidad activa en una ruta con `@RequierePermiso` → `409 sin_entidad_activa`.
    Además, una tabla con los **perfiles base** (Administrador, Presidencia, Tesorería, Secretaría,
    Hermano) con sus valores iniciales de S12 contra los endpoints actuales.
  - **`GET /api/yo`:** se mantiene el formato; se documenta en OpenAPI y se añade la prueba de que los
    permisos devueltos son los efectivos tras cambiar la matriz o los perfiles (sin volver a entrar).
  - **Frontend:**
    - Prueba unitaria que recorre las rutas de `gestion` y `plataforma` y falla si una pantalla (salvo
      la de inicio) no tiene guarda de permiso, de módulo o de SuperAdmin.
    - Prueba de que cada entrada del menú pide lo mismo que la guarda de su ruta (no se ve un enlace
      que lleve a «sin permiso», ni al revés).
    - Si la API responde `403 sin_permiso` (la matriz cambió mientras la persona trabajaba), se recarga
      `/api/yo` para que el menú y los botones se ajusten, además de ir a «sin permiso».
  - Documentación: ARQUITECTURA §3 «Permisos» con las cuatro anotaciones y cómo añadir un endpoint.
- No incluye:
  - Permisos de los módulos que aún no tienen API (Censo, Tablón, Tesorería…): llegan con sus épicas y
    quedarán cubiertos solos por la prueba automática.
  - Permisos por registro (p. ej. «solo mis datos» en el portal del hermano): llegan con E4.
  - Cambios en la matriz o en los perfiles (S12–S13).

## Diseño
- `comun/seguridad/SoloSesion.java` y `SinSesion.java` (`@Target TYPE, METHOD`, `String motivo()`).
- `InterceptorPermisos`: si la ruta empieza por `/api/` y no hay ninguna de las cuatro anotaciones →
  `AccessDeniedException` (403 `sin_permiso`, auditado) y log de aviso con el controlador.
  `@SoloSuperAdmin` sigue con `@PreAuthorize` y la regla de rutas de `/api/plataforma/**`.
- `ArquitecturaTest`: regla nueva sobre métodos de `@RestController` con anotaciones de *mapping*.
- Prueba de matriz: `PermisosPorEndpointIT` lee `RequestMappingHandlerMapping`, genera peticiones con
  valores de relleno en las variables de ruta (UUID aleatorio) y cuerpo `{}`; solo comprueba que la
  **autorización** responde lo esperado (que no sea 403 cuando hay permiso; el 400/404/422 posterior
  es válido).
- Sin migración.

## Pruebas obligatorias
- ArchUnit: controlador de prueba sin anotación → la regla falla (prueba de la propia regla).
- Interceptor: ruta sin declaración → 403 auditado.
- Matriz automática perfil × endpoint (arriba) y tabla de perfiles base.
- Acceso cruzado: con permiso en la entidad A, las rutas de B siguen dando 404/403 (las pruebas de
  acceso cruzado de S06–S13 se mantienen; la matriz automática usa siempre la entidad activa).
- `/api/yo` refleja un cambio de matriz en la siguiente petición.
- Frontend: rutas con guarda, menú ↔ guardas, recarga de `/api/yo` tras 403.

## Amenazas (STRIDE breve)
- **Elevación de privilegios** por endpoint olvidado → ArchUnit + cierre por defecto en ejecución.
- **Elevación** por `@SinSesion` mal usado → motivo obligatorio y coherencia con `SeguridadConfig`.
- **Suplantación de entidad** → los permisos salen solo del contexto validado (sin cambios).
- **Divulgación** por interfaz desfasada → la SPA es ayuda visual; el backend decide; recarga tras 403.

## Hecho cuando
Ningún endpoint sin declaración (la build falla si aparece uno) · matriz perfil × endpoint automática
en verde · `/api/yo` probado · guardas y menú probados en el frontend · documentación al día.
