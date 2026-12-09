# Estado — punto de reanudación

**Actualizado:** 2026-12-09

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11)
y **S01 — esqueleto del backend**: Spring Boot 4.1.3, Flyway (V1), seguridad que deniega por defecto,
errores `ProblemDetail` con código estable, OpenAPI solo en `dev`, reglas ArchUnit entre módulos,
Dockerfile y CI (`backend.yml`, `seguridad.yml`). 21 pruebas en verde; cobertura ≥ 85 %.

**En curso:** nada.

**Siguiente:** S02 (esqueleto del frontend) o S03 (entorno de desarrollo; depende de S01).

**Decisiones pendientes del responsable:** D-1 actos propios por tipo, D-2 formato de devoluciones del
banco, D-3 dominio (`docs/ESPECIFICACION.md` §11). Confirmar las de `decisiones-por-defecto.md`.

**Riesgos:** la verificación local de S01 se hizo con JDK 21 (`-Djava.version=21`); la de JDK 25 la hace
la CI. La compilación dentro de `docker build` no se pudo probar en la sesión en la nube (proxy con
certificado propio); la etapa de ejecución sí (ver `deuda-pruebas.md`).
