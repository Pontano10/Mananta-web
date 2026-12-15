# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S18);
**S01–S18** y la estabilización previa a S10, todo en `main` (#8–#21).
**S19** listados y búsqueda avanzada (sin migración): filtros de antigüedad, edad y acceso en la URL,
Excel, listado PDF con columnas elegidas y etiquetas A4 3 × 8, todo auditado. PR pendiente de revisión.
Con S19 queda completa la épica E3 (censo).

**Siguiente:** E4, portal del hermano (S20 inicio y mis datos).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). Permisos por registro («solo lo mío» en el portal)
llegan con E4 y usarán `membresia.hermano_id`.
