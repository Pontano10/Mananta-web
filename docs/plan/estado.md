# Estado — punto de reanudación

**Actualizado:** 2026-12-14

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S03** esqueletos y entorno de desarrollo; **S04** login por el BFF; **S05** núcleo multientidad;
**S07** ficheros y correo (V5); **S06** auditoría, cifrado y errores (V6); **S08** alta y gestión de
entidades por el SuperAdmin (V7); **S09** alta del Administrador e invitaciones (V8): accesos
pendientes con outbox hacia `/provision/apps/MANANTA/invitations` (`role=hermano`, `allowExisting`),
vinculación en el login solo con correo verificado, reenviar y anular, límite de 30 por hora, sección
«Administrador de la entidad» en la ficha del SuperAdmin y webhook `/api/integracion/auth/eventos`
(firma, idempotencia, orden; bloqueo, borrado y cambio de correo).

**Integrado en `main`:** S01–S09 (#8–#11). **Estabilización antes de S10:** recorrido real S04–S09 con
auth-server en `deploy/dev` (verde); arreglados la caducidad de invitaciones (7 días) y los mensajes de
validación en inglés; el recorrido S08–S09 queda en `dev-comprobar.sh --backend` (CI `entorno-dev`).
**Siguiente:** S10 (configuración de la entidad) o S11 (terminología por tipo); S13 reutiliza la
mecánica de invitaciones para el resto de usuarios.

**Pendiente del responsable:** D-1, D-2, D-3 (`ESPECIFICACION.md` §11) y las decisiones de S09 en
`decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy; se compila el JAR aparte
(ver `deuda-pruebas.md`, S03). El webhook real solo se probará al desplegar. Todo endpoint de negocio nuevo usa el kit de acceso cruzado.
