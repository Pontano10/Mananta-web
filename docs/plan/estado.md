# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S13);
**S01–S12** y la estabilización previa a S10, todo en `main` (#8–#15).
**S13** usuarios de la entidad (V12): membresía `BLOQUEADA`, API `/api/entidad/usuarios` (perfiles,
bloquear, desbloquear, retirar) y `/api/entidad/invitaciones`, reglas del Administrador (siempre uno,
nadie sobre sí mismo, solo un Administrador da ese perfil) y pantalla «Usuarios». PR pendiente de revisión.

**Siguiente:** S14 (aplicación de permisos: anotación obligatoria en todos los endpoints, `GET /api/yo`
con permisos efectivos, guardas de ruta).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). La regla «endpoint sin permiso declarado rompe la build» llega con S14. Tablón, Censo, etc. aún
no tienen API: sus permisos se guardan pero no protegen nada hasta sus épicas. Vincular un acceso a
la ficha del censo llega con S15.
