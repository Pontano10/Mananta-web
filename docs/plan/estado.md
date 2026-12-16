# Estado — punto de reanudación

**Actualizado:** 2026-12-16

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S25);
**S01–S24** y la estabilización previa a S10, todo en `main` (#8–#27). Épicas E3 (censo) y E4 completas.
**S25** actas (migración `V21`): una por convocatoria celebrada, editor, aprobación con número
correlativo por año y PDF definitivo con huella, inmutable por API y por SQL (triggers), diligencias,
PDF con logotipo y libro del año con índice. PR pendiente de revisión.

**Siguiente:** S26 envíos con enlace seguro (cierra E5).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (631 kB):
es un aviso, no rompe la build.
