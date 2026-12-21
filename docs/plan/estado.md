# Estado — punto de reanudación

**Actualizado:** 2026-12-22 (S38 fusionado y decisiones confirmadas)

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S38);
**S01–S38** y las estabilizaciones (antes de S10, de E6, E7 y E8), todo en `main` (#8–#45). Épicas E3–E8 completas.

**En curso:** nada. **Siguiente:** S39 cobro mensual por remesa SEPA (datos de acreedor de Mananta y mandato de cada
entidad). Pedidos nuevos en el backlog: S49 cobro por asistencia (faltan decisiones) y S50 cuota de ingreso (definido).

**Pendiente del responsable:** D-1, **D-2** (fichero de devoluciones de ejemplo), D-3, **D-4** (caracteres,
versión pain.008, antelación, BIC del acreedor —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; probar con
una remesa de prueba antes del primer cobro real), probar la restauración de una copia de seguridad antes de
cobrar con datos reales, revisar las categorías y códigos PGC de S33 con quien lleve las cuentas.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (644 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
