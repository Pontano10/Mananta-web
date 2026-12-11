# Estado — punto de reanudación

**Actualizado:** 2026-12-10

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S03** esqueletos y entorno de desarrollo; **S04** login por el BFF (sesión en PostgreSQL, CSRF,
`/api/yo`, `/api/salir`, Back-Channel Logout); **S05** núcleo multientidad: `entidad` y `membresia` (V4),
`EntidadScoped` con filtro de Hibernate siempre activo (también por clave) y verificación de
`entidad_id` al escribir y cargar, `ContextoEntidad` validado en cada petición, `PUT
/api/yo/entidad-activa` (rota la sesión), `403 entidad_suspendida`, `409 sin_entidad_activa`, kit
`PruebaAccesoCruzado` y reglas ArchUnit; frontend con «Elige tu entidad» y selector.
Backend: 74 pruebas, cobertura 93,7 %. Frontend: 61 unitarias y 14 e2e.

**En curso:** S07 (ficheros y correo). **Después:** S06 (auditoría, cifrado y errores).

**Decisiones pendientes del responsable:** D-1 actos propios por tipo, D-2 formato de devoluciones del
banco, D-3 dominio (`docs/ESPECIFICACION.md` §11). Confirmar las de `decisiones-por-defecto.md`.

**Riesgos:** sin JDK 25 ni auth-server en la nube (los verifica la CI); todo endpoint de negocio nuevo
usa el kit de acceso cruzado. Ver `deuda-pruebas.md`.
