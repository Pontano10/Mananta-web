# Estado — punto de reanudación

**Actualizado:** 2026-12-22 (S40 en revisión)

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S40);
**S01–S39** y las estabilizaciones (antes de S10, de E6, E7 y E8), todo en `main` (#8–#47). Épicas E3–E8 completas.

**En curso:** S40 impago y suspensión (migración `V36`, cierra E9), en PR pendiente de revisión; decisiones por
defecto de S40 sin confirmar.
**Siguiente:** S50 cuota de ingreso (definido), /estabilizar E9 o S41 donativos. S49 cobro por asistencia: faltan
decisiones.

**Pendiente del responsable:** poner los datos de Mananta como
acreedor en `/plataforma/cobros` y el mandato de cada entidad; D-1, **D-2**, D-3, **D-4** (caracteres, versión
pain.008, antelación, BIC —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; también para la remesa de Mananta);
probar la restauración de una copia antes de cobrar con datos reales; revisar las categorías PGC de S33.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (644 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
