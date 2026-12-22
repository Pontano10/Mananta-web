# Estado — punto de reanudación

**Actualizado:** 2026-12-22 (estabilización de E9 en revisión)

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S40);
**S01–S40** y las estabilizaciones (antes de S10, de E6, E7 y E8), todo en `main` (#8–#48). Épicas E3–E9 completas.

**En curso:** estabilización de E9 (migración `V37`, ficha `docs/slices/E9-estabilizacion.md`), en PR pendiente de
revisión; su decisión por defecto (el mes que queda fuera de la remesa queda pendiente, cambia S39) está por confirmar.
**Siguiente:** S50 cuota de ingreso (definido) o S41 donativos. S49 cobro por asistencia: faltan decisiones.

**Pendiente del responsable:** poner los datos de Mananta como
acreedor en `/plataforma/cobros` y el mandato de cada entidad; D-1, **D-2**, D-3, **D-4** (caracteres, versión
pain.008, antelación, BIC —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; también para la remesa de Mananta);
probar la restauración de una copia antes de cobrar con datos reales; revisar las categorías PGC de S33; un medio de
contacto de Mananta (correo o teléfono) para el aviso de impago.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (646 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
