# Estado — punto de reanudación

**Actualizado:** 2026-12-14

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S03** esqueletos y entorno de desarrollo; **S04** login por el BFF; **S05** núcleo multientidad;
**S07** ficheros en S3 y correo con cola (V5); **S06** auditoría, cifrado en columna y errores (V6);
**S08** alta y gestión de entidades por el SuperAdmin (V7): API `/api/plataforma/entidades`
(`@SoloSuperAdmin`), perfiles base y cargos del tipo al crear, validación de CIF/IBAN/acreedor SEPA y
colores, `SUSPENDIDA` y `SOLO_LECTURA` (`409 entidad_solo_lectura`) aplicados en el filtro común, y
pantallas `/plataforma/entidades`.

**Pendiente de integrar (apilados):** PR #8 (S07) → #9 (S06) → PR de S08 (#7 duplicado). **Siguiente:** S09 (alta del Administrador e invitaciones) o S10/S11, que ya pueden empezar.

**Pendiente del responsable:** D-1, D-2, D-3 (`ESPECIFICACION.md` §11) y confirmar
`decisiones-por-defecto.md` (S08: slug automático, CIF único, motivo en la auditoría, tamaño inicial).

**Riesgos:** sin JDK 25, Docker ni auth-server en la nube (las pruebas de integración las ejecuta la
CI); todo endpoint de negocio nuevo usa el kit de acceso cruzado y todo servicio con datos personales
o dinero llama al `Auditor`. Falta añadir el correo de prueba a `scripts/dev-comprobar.sh`.
