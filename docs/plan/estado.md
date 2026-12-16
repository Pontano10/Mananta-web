# Estado — punto de reanudación

**Actualizado:** 2026-12-16

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S23);
**S01–S22** y la estabilización previa a S10, todo en `main` (#8–#25). Épica E3 (censo) completa.
**S23** documentos (migración `V19`): carpetas hasta 3 niveles, versiones (hasta 20), visibilidad por
documento (interno, solo cargos, todos, selección), descarga auditada y limitada; biblioteca en Gestión,
página en el portal y «Documentos recientes» en el inicio. PR pendiente de revisión. Con S23, E4 completa.

**Siguiente:** S24 convocatorias (E5).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (631 kB):
es un aviso, no rompe la build.
