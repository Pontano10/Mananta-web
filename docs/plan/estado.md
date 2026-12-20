# Estado — punto de reanudación

**Actualizado:** 2026-12-20 (estabilización de E8)

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S37);
**S01–S37** y las estabilizaciones (antes de S10, de E6 y de E7), todo en `main` (#8–#42). Épicas E3–E8 completas.

**En curso:** estabilización de las reservas E8 (`docs/slices/E8-estabilizacion.md`, migración `V33`), PR
pendiente de revisión. **Siguiente:** S38 planes y periodo de prueba (E9).

**Pendiente del responsable:** D-1, **D-2** (fichero de devoluciones de ejemplo), D-3, **D-4** (caracteres,
versión pain.008, antelación, BIC del acreedor —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; probar con
una remesa de prueba antes del primer cobro real), probar la restauración de una copia de seguridad antes de
cobrar con datos reales, revisar las categorías y códigos PGC de S33 con quien lleve las cuentas, confirmar las
decisiones de S09 y de la estabilización de E8 en `decisiones-por-defecto.md`.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (644 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
