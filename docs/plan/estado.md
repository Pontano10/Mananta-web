# Estado — punto de reanudación

**Actualizado:** 2026-12-18

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S33);
**S01–S32** y las estabilizaciones (antes de S10 y de E6), todo en `main` (#8–#36). Épicas E3–E6 completas.

**En curso:** S33 ingresos y gastos (primera de E7), ficha `docs/slices/S33-ingresos-y-gastos.md` confirmada,
migración `V29`, PR pendiente de revisión. Libro con cuentas, categorías, apuntes automáticos de cobros, saldos
y cierre de ejercicio inmutable (servicio y *triggers*).

**Siguiente:** S34 proveedores y facturas recibidas o S35 informes de tesorería.

**Pendiente del responsable:** D-1, **D-2** (fichero de devoluciones de ejemplo), D-3, **D-4** (caracteres,
versión pain.008, antelación, BIC del acreedor —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; probar con
una remesa de prueba antes del primer cobro real), probar la restauración de una copia de seguridad antes de
cobrar con datos reales, revisar las categorías y códigos PGC de S33 con quien lleve las cuentas, y las
decisiones de S09 en `decisiones-por-defecto.md`.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial del frontend supera el presupuesto (644 kB > 600 kB): aviso, no rompe la build.
`MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces.
