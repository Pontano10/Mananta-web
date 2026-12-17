# Estado — punto de reanudación

**Actualizado:** 2026-12-17

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S31);
**S01–S30** y la estabilización previa a S10, todo en `main` (#8–#33). Épicas E3, E4 y E5 completas.
**S27–S29** cuotas ordinarias (`V23`), extraordinarias (`V24`) y cobros manuales con estados (`V25`).
**S30** remesas SEPA (`V26`): un cargo por pagador y mandato, FRST/RCUR por el
historial del mandato, fecha de cobro en día hábil TARGET (+2 hábiles), fichero `pain.008.001.08` validado
contra el XSD oficial y guardado cifrado, o envío manual con relación de cargos (Excel/PDF); estados
GENERADA → CARGADA (cobros `DOMICILIACION`) o ANULADA; recibo `REMESADO` bloqueado para cobros a mano.

**S31** devoluciones (`V27`, PR pendiente de revisión): pain.002 `.001.03`/`.001.10` o marcado a mano, recibo
`DEVUELTO`, gastos como recibo aparte, «volver a remesar»; el mismo fichero no se aplica dos veces.

**Siguiente:** S32 portal «mis recibos» (E6 se cierra con él).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2 (pedir al banco un fichero de devoluciones
de ejemplo y confirmar que es pain.002), D-3, **D-4** (caracteres, versión del
mensaje y antelación que admite el banco; confirmar antes del primer cobro real con una remesa de prueba) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (643 kB ahora):
es un aviso, no rompe la build. `MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces (`422
url_publica_no_configurada` si falta).
