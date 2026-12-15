# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S16);
**S01–S15** y la estabilización previa a S10, todo en `main` (#8–#18).
**S16** altas, bajas y antigüedad (migración `V14`): periodos de pertenencia, baja con motivo (retira
el acceso), reingreso, corrección del historial, regla de antigüedad por entidad (periodo actual por
defecto), censo filtrado por estado y ordenado por antigüedad, renumeración con vista previa. PR
pendiente de revisión.

**Siguiente:** S17 (categorías de cuota —incluido su campo en la ficha—, pagador y mandato SEPA) o S19
(listados y búsqueda avanzada, depende de S16).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). Permisos por registro («solo lo mío» en el portal)
llegan con E4 y usarán `membresia.hermano_id`.
