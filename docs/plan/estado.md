# Estado — punto de reanudación

**Actualizado:** 2026-12-17

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S32);
**S01–S32** y la estabilización previa a S10, todo en `main` (#8–#35). Épicas E3, E4, E5 y E6 completas.

**En curso:** estabilización de la tesorería (E6) antes del primer cobro real, ficha
`docs/slices/E6-estabilizacion.md` (pendiente de confirmar), migración `V28`, PR pendiente de revisión. Sin
cobros dobles (cobro domiciliado, remesa descargada), rechazos del banco, lectura segura del pain.002, errores
500 → 409/422, importes con punto en el móvil y estados de carga/error. Suite completa verde antes de los
cambios (backend 665 pruebas, 95,5 % de líneas; frontend 391).

**Siguiente:** E7 (S33 ingresos y gastos).

**Pendiente del responsable:** D-1, **D-2** (fichero de devoluciones de ejemplo), D-3, **D-4** (caracteres,
versión pain.008, antelación, BIC del acreedor —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto; probar con
una remesa de prueba antes del primer cobro real), probar la restauración de una copia de seguridad antes de
cobrar con datos reales, y las decisiones de S09 en `decisiones-por-defecto.md`.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial del frontend supera el presupuesto (643 kB > 600 kB): aviso, no rompe la build.
`MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces.
