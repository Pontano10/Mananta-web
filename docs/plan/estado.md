# Estado — punto de reanudación

**Actualizado:** 2026-12-22 (S39 en revisión)

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S39);
**S01–S38** y las estabilizaciones (antes de S10, de E6, E7 y E8), todo en `main` (#8–#46). Épicas E3–E8 completas.

**En curso:** S39 cobro mensual a las entidades por remesa SEPA (migración `V35`), en PR pendiente de revisión.
**Siguiente:** S40 impago y suspensión (cierra E9). Pedidos en el backlog: S49 cobro por asistencia (faltan
decisiones) y S50 cuota de ingreso (definido).

**Pendiente del responsable:** confirmar las decisiones por defecto de S39; poner los datos de Mananta como
acreedor en `/plataforma/cobros` y el mandato de cada entidad; D-1, **D-2**, D-3, **D-4** (caracteres, versión
pain.008, antelación, BIC —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; también para la remesa de Mananta);
probar la restauración de una copia antes de cobrar con datos reales; revisar las categorías PGC de S33.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (644 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
