# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S18);
**S01–S17** y la estabilización previa a S10, todo en `main` (#8–#20).
**S18** importación y exportación del censo (sin migración): plantilla Excel, validación previa con
informe por fila y columna, alta de todo o nada que omite a los que ya están, y exportación a Excel
con los filtros del censo e IBAN enmascarado. PR pendiente de revisión.

**Siguiente:** S19 (listados y búsqueda avanzada) o empezar E4 (portal del hermano).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). Permisos por registro («solo lo mío» en el portal)
llegan con E4 y usarán `membresia.hermano_id`.
