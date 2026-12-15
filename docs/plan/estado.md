# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S14);
**S01–S13** y la estabilización previa a S10, todo en `main` (#8–#16).
**S14** aplicación de permisos (sin migración): `@SoloSesion` y `@SinSesion` junto a `@RequierePermiso`
y `@SoloSuperAdmin`; ArchUnit rompe la build si un endpoint no declara permiso; el interceptor cierra
por defecto; `PermisosPorEndpointIT` prueba todas las rutas perfil × endpoint; en Angular, prueba de
guardas y menú, y recarga de `/api/yo` tras un `403`. PR pendiente de revisión.

**Siguiente:** S15 (ficha de hermano), primera épica de negocio: sus endpoints quedarán cubiertos solos
por la prueba de permisos.

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). Permisos por registro («solo lo mío» en el portal) llegan con E4. Vincular un acceso a la ficha
del censo llega con S15.
