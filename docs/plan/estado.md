# Estado — punto de reanudación

**Actualizado:** 2026-12-17

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S32);
**S01–S31** y la estabilización previa a S10, todo en `main` (#8–#34). Épicas E3, E4 y E5 completas.
**S27–S31** cuotas, extraordinarias, cobros, remesas SEPA (`V26`) y devoluciones (`V27`).
**S32** portal «mis recibos» (sin migración, PR pendiente de revisión): cada hermano ve sus recibos y los que
paga según el pagador fijado en el recibo, sin anulados ni notas internas, con detalle y PDF. **Cierra E6.**

**Siguiente:** E7 (S33 ingresos y gastos) o, si se prefiere asegurar antes lo hecho, un `/estabilizar` de la
tesorería (E6) antes del primer cobro real.

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2 (pedir al banco un fichero de devoluciones
de ejemplo y confirmar que es pain.002), D-3, **D-4** (caracteres, versión del
mensaje y antelación que admite el banco; confirmar antes del primer cobro real con una remesa de prueba) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (643 kB ahora):
es un aviso, no rompe la build. `MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces (`422
url_publica_no_configurada` si falta).
