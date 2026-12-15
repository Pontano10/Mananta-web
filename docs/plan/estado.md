# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S15);
**S01–S14** y la estabilización previa a S10, todo en `main` (#8–#17).
**S15** ficha de hermano (migración `V13`): censo con DNI, IBAN, teléfono, dirección y código postal
cifrados, número y DNI únicos por entidad, búsqueda por nombre/número/DNI, IBAN siempre enmascarado y
consulta auditada; dar acceso desde la ficha, vincular y desvincular (exige también `ACCESOS:EDITAR`).
Pantallas «Censo» y «Ficha de hermano». PR pendiente de revisión.

**Siguiente:** S16 (altas, bajas y antigüedad) o S17 (categorías de cuota —incluido su campo en la
ficha—, pagador y mandato SEPA).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). Permisos por registro («solo lo mío» en el portal)
llegan con E4 y usarán `membresia.hermano_id`.
