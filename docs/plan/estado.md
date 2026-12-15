# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S17);
**S01–S16** y la estabilización previa a S10, todo en `main` (#8–#19).
**S17** categorías de cuota, pagador y mandato SEPA (migración `V15`): categorías por entidad con una
por defecto, pagador sin cadenas ni ciclos (la baja libera a sus dependientes), mandato CORE con
referencia única por entidad y avisos de cobro en la ficha. PR pendiente de revisión.

**Siguiente:** S18 (importación y exportación, depende de S17) o S19 (listados y búsqueda avanzada).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). Permisos por registro («solo lo mío» en el portal)
llegan con E4 y usarán `membresia.hermano_id`.
