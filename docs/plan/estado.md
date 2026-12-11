# Estado — punto de reanudación

**Actualizado:** 2026-12-11

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S03** esqueletos y entorno de desarrollo; **S04** login por el BFF; **S05** núcleo multientidad
(`EntidadScoped`, filtro de Hibernate, `ContextoEntidad`, kit `PruebaAccesoCruzado`); **S07** ficheros y
correo (V5): `ServicioFicheros` sobre S3 con tipos y límites por módulo, descarga como adjunto y URL
firmadas; `ServicioCorreo` con plantillas y marca de la entidad, cola `correo_saliente` con reintentos,
tarea con ShedLock y purga; correo de prueba en `dev`. Las pruebas de integración arrancan PostgreSQL 18,
SeaweedFS y Mailpit (con «chaos») en Testcontainers.
Backend: 121 pruebas, cobertura ≈ 92 %. Frontend: 62 unitarias y 14 e2e.

**En curso:** nada. **Siguiente:** S06 (auditoría, cifrado y errores; depende de S05). Al cerrarla,
auditar subidas, descargas y envíos de correo (ver `deuda-pruebas.md`).

**Decisiones pendientes del responsable:** D-1 actos propios por tipo, D-2 formato de devoluciones del
banco, D-3 dominio (`docs/ESPECIFICACION.md` §11). Confirmar las de `decisiones-por-defecto.md`.
Documentar en `.env.example` las variables nuevas de S07 (lista en `ARQUITECTURA.md` §6).

**Riesgos:** sin JDK 25 ni auth-server en la nube (los verifica la CI); todo endpoint de negocio nuevo
usa el kit de acceso cruzado. Ver `deuda-pruebas.md`.
