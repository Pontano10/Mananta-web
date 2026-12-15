# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S20);
**S01–S19** y la estabilización previa a S10, todo en `main` (#8–#22). Épica E3 (censo) completa.
**S20** portal del hermano, inicio y mis datos (migración `V16`): la ficha sale de la sesión, el
pagador ve a sus dependientes con datos reducidos y el hermano pide cambios de datos que Secretaría
aplica o rechaza, con aviso por correo. PR pendiente de revisión.

**Siguiente:** S21 tablón de anuncios (E4).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (631 kB):
es un aviso, no rompe la build.
