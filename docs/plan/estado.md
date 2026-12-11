# Estado — punto de reanudación

**Actualizado:** 2026-12-11

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S03** esqueletos y entorno de desarrollo; **S04** login por el BFF; **S05** núcleo multientidad;
**S07** ficheros en S3 y correo con cola de salida (V5); **S06** auditoría de solo inserción (V6) con
login, salida, cambio de entidad, accesos denegados y cruzados, ficheros y correo; cifrado en columna
AES-256-GCM con rotación de clave (`CampoCifrado`) y huella HMAC (`HuellaBusqueda`); `X-Request-Id` en
respuesta, logs y auditoría; logs JSON en `prod`; catálogo de errores en OpenAPI.
Backend: 157 pruebas, cobertura ≈ 93 %. Frontend: 62 unitarias y 14 e2e.

**Pendiente de integrar:** PR #8 (S07) y el PR de S06, que va apilado sobre S07.
**Siguiente:** S08 (alta de entidades por el SuperAdmin), que ya puede auditar y cifrar.

**Decisiones pendientes del responsable:** D-1 actos propios por tipo, D-2 formato de devoluciones del
banco, D-3 dominio (`docs/ESPECIFICACION.md` §11). Confirmar las de `decisiones-por-defecto.md`.
Documentar en `.env.example` las variables nuevas de S07 y S06 (lista en `ARQUITECTURA.md` §6 y §7).

**Riesgos:** sin JDK 25 ni auth-server en la nube (los verifica la CI); todo endpoint de negocio nuevo
usa el kit de acceso cruzado y todo servicio con datos personales o dinero llama al `Auditor`.
