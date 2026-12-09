# Cambios

## Sin publicar

- Especificación, arquitectura, ADR 0001–0006, backlog y fichas de S01–S11.
- S01: esqueleto del backend (Spring Boot 4.1.3, Java 25, PostgreSQL 18 con Flyway, OpenAPI en `dev`,
  errores `ProblemDetail` con código estable, reglas de arquitectura, Dockerfile y CI).
- S02: esqueleto del frontend (Angular 22, Material, i18n sin recompilar, layout adaptable y
  accesible, tema por entidad con contraste AA, interceptores CSRF y de errores, páginas de error;
  CI con lint, pruebas, build y e2e con axe).
- Cabecera: sin sesión ofrece «Iniciar sesión» y ya no muestra «Cambiar de entidad»; el selector y
  el nombre de usuario solo aparecen con sesión. Los botones de la barra usan el color de texto de la
  barra (contraste AA sobre el color de la entidad).
- S03: entorno de desarrollo con un comando (`scripts/dev.sh`): PostgreSQL 18, S3 (SeaweedFS),
  Mailpit y auth-server con la aplicación `MANANTA` sembrada; prueba de humo con login real en la CI;
  guía `docs/DESARROLLO.md`. MinIO se sustituye por SeaweedFS en la documentación.
