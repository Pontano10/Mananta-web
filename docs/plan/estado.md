# Estado — punto de reanudación

**Actualizado:** 2026-12-16

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S26);
**S01–S25** y la estabilización previa a S10, todo en `main` (#8–#28). Épicas E3 (censo) y E4 completas.
**S26** envíos con enlace seguro (migración `V22`): un enlace personal por hermano con token de 256 bits
(solo su hash en BD, en el fragmento `/enlace#token`), actas aprobadas y documentos, caducidad 1–90 días,
registro de envíos y accesos, revocar y reenviar, página pública sin menú y límites por IP y por enlace
en PostgreSQL. Cierra E5. PR pendiente de revisión.

**Siguiente:** S27 cuotas ordinarias y generación de recibos (E6, tesorería).

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). El presupuesto del bundle inicial del frontend (600 kB) ya se superaba antes de S20 (635 kB):
es un aviso, no rompe la build. `MANANTA_URL_PUBLICA` es obligatoria para enviar enlaces (`422
url_publica_no_configurada` si falta).
