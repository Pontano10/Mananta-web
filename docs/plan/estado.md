# Estado — punto de reanudación
**Actualizado:** 2026-12-11

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S03** esqueletos y entorno de desarrollo; **S04** login por el BFF (sesión en PostgreSQL, CSRF,
Back-Channel Logout); **S05** núcleo multientidad (`EntidadScoped` con filtro siempre activo,
`ContextoEntidad`, cambio de entidad, kit `PruebaAccesoCruzado`, selector en el frontend); **S06**
auditoría (V5, solo inserción; login, salida, cambio de entidad y accesos denegados), `CampoCifrado`
AES-256-GCM con rotación, `HuellaBusqueda`, catálogo de errores en OpenAPI, `X-Request-Id`, logs JSON
en `prod` y filtro de datos sensibles. Backend: 118 pruebas, cobertura 94,9 %. Frontend: 61 + 14 e2e.

**En curso:** nada. **Siguiente:** S07 (ficheros y correo; depende de S06).

**Decisiones pendientes del responsable:** D-1 actos propios por tipo, D-2 formato de devoluciones del
banco, D-3 dominio (`docs/ESPECIFICACION.md` §11). Confirmar `decisiones-por-defecto.md` (entre ellas,
la retención de la auditoría).

**Riesgos:** sin JDK 25 ni auth-server en la nube (los verifica la CI). Endpoints nuevos: kit de acceso
cruzado y `Auditor` si escriben datos personales o dinero. `.env.example` no documenta aún las variables
`MANANTA_CLAVES_CIFRADO`, `MANANTA_CLAVE_CIFRADO_ACTIVA` y `MANANTA_CLAVE_HUELLA`. Ver `deuda-pruebas.md`.
