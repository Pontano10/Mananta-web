# Estado — punto de reanudación

**Actualizado:** 2026-12-16

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S24);
**S01–S23** y la estabilización previa a S10, todo en `main` (#8–#26). Épicas E3 (censo) y E4 completas.
**S24** convocatorias (migración `V20`): orden del día, destinatarios como el tablón, envío por correo
con registro (reenviar no duplica), evento ligado en el calendario, confirmación en el portal,
asistencia y quórum. PR pendiente de revisión.

**Siguiente:** S25 actas (E5).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (631 kB):
es un aviso, no rompe la build.
