# Estado — punto de reanudación

**Actualizado:** 2026-12-16

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S28);
**S01–S28** y la estabilización previa a S10, todo en `main` (#8–#31). Épicas E3, E4 y E5 completas.
**S27** cuotas ordinarias y recibos (`V23`): cuota anual por categoría, fraccionamiento por entidad y hermano,
«generar hasta un mes» idempotente, número correlativo `2026/000123`.
**S28** cuotas extraordinarias (`V24`): concepto, importe, fecha de cargo y 1–12 plazos; a todos, categorías o
hermanos concretos; borrador → emitida (un recibo por hermano y plazo, misma tabla y numeración que los
ordinarios, idempotente); añadir/quitar hermanos y retirar mientras estén pendientes.
**S29** cobros manuales y estados (`V25`, PR pendiente de revisión): estados PENDIENTE/PARCIAL/COBRADO/ANULADO,
cobros en efectivo o transferencia (parciales, conjuntos por pagador), anulación con motivo, PDF del recibo,
morosidad por pagador con Excel; `RecibosService.remesables()` deja listo lo que S30 puede remesar.

**Siguiente:** S30 remesas SEPA (pain.008).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (635 kB):
es un aviso, no rompe la build. `MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces (`422
url_publica_no_configurada` si falta).
