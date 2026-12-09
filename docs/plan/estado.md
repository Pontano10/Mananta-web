# Estado — punto de reanudación

**Actualizado:** 2026-12-09

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11)
y **S01 — esqueleto del backend**: Spring Boot 4.1.3, Flyway (V1), seguridad que deniega por defecto,
errores `ProblemDetail` con código estable, OpenAPI solo en `dev`, reglas ArchUnit entre módulos,
Dockerfile y CI (`backend.yml`, `seguridad.yml`). 21 pruebas en verde; cobertura ≥ 85 %.

**S02 — esqueleto del frontend**: Angular 22 con Material, i18n en ejecución (`public/i18n/es.json`),
layout adaptable con menú según sesión y permisos, tema por variables CSS con contraste AA,
interceptores (CSRF, 401/403, `ProblemDetail`), páginas de error y comprobación de textos sin traducir.
CI `frontend.yml`: formato, lint, pruebas, build y e2e con Playwright + axe a 360 y 1440 px.

**S03 — entorno de desarrollo**: `scripts/dev.sh` levanta PostgreSQL 18, S3 (SeaweedFS), Mailpit y
auth-server (submódulo fijado) con la aplicación `MANANTA` sembrada desde
`config/auth-server/mananta.json`. Prueba de humo `scripts/dev-comprobar.sh` en la CI (`entorno-dev.yml`).
Guía en `docs/DESARROLLO.md`.

**En curso:** nada.

**Siguiente:** S04 (login con auth-server mediante el BFF; depende de S01, S02 y S03).

**Decisiones pendientes del responsable:** D-1 actos propios por tipo, D-2 formato de devoluciones del
banco, D-3 dominio (`docs/ESPECIFICACION.md` §11). Confirmar las de `decisiones-por-defecto.md`.

**Riesgos:** la verificación local de S01 se hizo con JDK 21 (`-Djava.version=21`); la de JDK 25 la hace
la CI. La compilación dentro de `docker build` no se pudo probar en la sesión en la nube (proxy con
certificado propio); la etapa de ejecución sí (ver `deuda-pruebas.md`). Del entorno de S03, la imagen de
auth-server, Mailpit y la siembra con Node 26 solo se han probado en la CI (Docker Hub limita las
descargas en la sesión en la nube).
