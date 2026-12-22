# Estado — punto de reanudación

**Actualizado:** 2026-12-22 (S42 modelo 182 en revisión)

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S42);
**S01–S41** y las estabilizaciones (antes de S10, de E6, E7, E8 y E9), todo en `main` (#8–#50). Épicas E3–E9 completas.

**En curso:** S42 modelo 182 (migración `V39`, ficha `docs/slices/S42-modelo-182.md`), en PR pendiente de revisión;
cierra E10. Sus decisiones por defecto están pendientes de confirmar.
**Siguiente:** S50 cuota de ingreso (definido), `/estabilizar` E10 o S43 VeriFactu (requiere análisis). S49 cobro por
asistencia: faltan decisiones.

**Pendiente del responsable:** poner los datos de Mananta como
acreedor en `/plataforma/cobros` y el mandato de cada entidad; D-1, **D-2**, D-3, **D-4** (caracteres, versión
pain.008, antelación, BIC —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; también para la remesa de Mananta);
probar la restauración de una copia antes de cobrar con datos reales; revisar las categorías PGC de S33; un medio de
contacto de Mananta (correo o teléfono) para el aviso de impago; que cada entidad confirme con su gestoría su
régimen fiscal antes de emitir certificados de donativos y el modelo 182 (porcentajes y recurrencia).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (646 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
