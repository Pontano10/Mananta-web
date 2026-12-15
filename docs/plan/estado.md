# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S22);
**S01–S21** y la estabilización previa a S10, todo en `main` (#8–#24). Épica E3 (censo) completa.
**S22** calendario (migración `V18`): eventos con tipo de acto, todo el día o con horas, varios días,
lugar y visibilidad «todos» / «solo cargos»; cancelar y borrar; vistas de mes, semana y lista en
Gestión y en el portal, y próximos eventos en el inicio del portal. PR pendiente de revisión.

**Siguiente:** S23 documentos (E4).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (631 kB):
es un aviso, no rompe la build.
