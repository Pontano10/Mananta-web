# Cambios

## Sin publicar

- Especificación, arquitectura, ADR 0001–0006, backlog y fichas de S01–S11.
- S01: esqueleto del backend (Spring Boot 4.1.3, Java 25, PostgreSQL 18 con Flyway, OpenAPI en `dev`,
  errores `ProblemDetail` con código estable, reglas de arquitectura, Dockerfile y CI).
- S03: entorno de desarrollo con un comando (`scripts/dev.sh`): PostgreSQL 18, S3 (SeaweedFS),
  Mailpit y auth-server con la aplicación `MANANTA` sembrada; prueba de humo con login real en la CI;
  guía `docs/DESARROLLO.md`. MinIO se sustituye por SeaweedFS en la documentación.
