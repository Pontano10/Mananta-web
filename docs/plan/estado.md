# Estado — punto de reanudación

**Actualizado:** 2026-12-16

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S30);
**S01–S29** y la estabilización previa a S10, todo en `main` (#8–#32). Épicas E3, E4 y E5 completas.
**S27–S29** cuotas ordinarias (`V23`), extraordinarias (`V24`) y cobros manuales con estados (`V25`).
**S30** remesas SEPA (`V26`, PR pendiente de revisión): un cargo por pagador y mandato, FRST/RCUR por el
historial del mandato, fecha de cobro en día hábil TARGET (+2 hábiles), fichero `pain.008.001.08` validado
contra el XSD oficial y guardado cifrado, o envío manual con relación de cargos (Excel/PDF); estados
GENERADA → CARGADA (cobros `DOMICILIACION`) o ANULADA; recibo `REMESADO` bloqueado para cobros a mano.

**Siguiente:** S31 devoluciones (necesita D-2: formato del fichero del banco) o S32 portal «mis recibos».

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3, **D-4** (caracteres, versión del
mensaje y antelación que admite el banco; confirmar antes del primer cobro real con una remesa de prueba) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (643 kB ahora):
es un aviso, no rompe la build. `MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces (`422
url_publica_no_configurada` si falta).
