# Estado — punto de reanudación

**Actualizado:** 2026-12-21 (S38 planes y periodo de prueba)

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S38);
**S01–S37** y las estabilizaciones (antes de S10, de E6, E7 y E8), todo en `main` (#8–#43). Épicas E3–E8 completas.

**En curso:** S38 planes y periodo de prueba (`docs/slices/S38-planes-y-periodo-de-prueba.md`, migración `V34`), PR
pendiente de revisión. **Siguiente:** S39 cobro mensual por remesa SEPA (datos de acreedor de Mananta y mandato de
cada entidad; decidir desde qué mes se cobra según `activa_desde`).

**Pendiente del responsable:** D-1, **D-2** (fichero de devoluciones de ejemplo), D-3, **D-4** (caracteres,
versión pain.008, antelación, BIC del acreedor —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; probar con
una remesa de prueba antes del primer cobro real), probar la restauración de una copia de seguridad antes de
cobrar con datos reales, revisar las categorías y códigos PGC de S33 con quien lleve las cuentas, confirmar las
decisiones de S09 y de S38 (IVA incluido, plan por defecto, sin prorrateo) en `decisiones-por-defecto.md`.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (644 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
