# Estado — punto de reanudación

**Actualizado:** 2026-12-16

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S27);
**S01–S26** y la estabilización previa a S10, todo en `main` (#8–#29). Épicas E3, E4 y E5 completas.
**S27** cuotas ordinarias y recibos (migración `V23`): cuota anual por categoría y ejercicio, fraccionamiento
anual/semestral/trimestral/mensual por entidad y por hermano, «generar hasta un mes» idempotente, prorrateo
opcional en altas, número correlativo `2026/000123`, pagador y forma de pago prevista, deshacer la última
generación. Pantallas «Tesorería» y sección «Cuota y recibos» en la ficha. PR pendiente de revisión.

**Siguiente:** S28 cuotas extraordinarias (E6) o S29 cobros manuales y estados.

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (635 kB):
es un aviso, no rompe la build. `MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces (`422
url_publica_no_configurada` si falta).
