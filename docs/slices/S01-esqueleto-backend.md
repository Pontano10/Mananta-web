# S01 · Esqueleto del backend

**Épica:** E0 · **Depende de:** — · **Estado:** pendiente

## Objetivo
Dejar un backend Spring Boot que compila, arranca contra PostgreSQL 18, migra con Flyway, documenta
su API y verifica en CI las reglas de arquitectura que protegen el resto del proyecto.

## Leer antes
CLAUDE.md §3–§4 y §6 · ARQUITECTURA §2 · ADR-0003, ADR-0005.

## Alcance
- Incluye:
  - `backend/` con Maven Wrapper; `spring-boot-starter-parent` 4.1.x (última de parches);
    `java.version` 25.
  - Starters: web, validation, security, actuator, data-jpa; `flyway-core` y
    `flyway-database-postgresql`; driver PostgreSQL; `springdoc-openapi-starter-webmvc-ui`
    (versión compatible con Boot 4.1); Testcontainers (`postgresql`, `junit-jupiter`); ArchUnit.
  - Paquete raíz `es.mananta` y paquetes de dominio vacíos con `package-info.java` (ARQUITECTURA §2).
  - Perfiles `dev`, `test` y `prod`; toda la configuración sensible por variables de entorno
    (`MANANTA_DB_URL`, `MANANTA_DB_USER`, `MANANTA_DB_PASSWORD`…), sin valores reales en el repo.
  - `V1__base.sql`: extensión `pgcrypto` si hace falta y tabla `shedlock` (se usará en S07).
  - `ManejadorErrores` global con `ProblemDetail` y propiedad `error` (código estable).
  - Seguridad provisional: todo denegado salvo `/actuator/health` y, en `dev`, `/swagger-ui/**` y
    `/v3/api-docs/**`.
  - Pruebas de arquitectura: los paquetes de dominio no dependen entre sí salvo a través de sus
    `*Service` públicos; `comun` no depende de ningún dominio.
  - `Dockerfile` multietapa (JDK 25 para compilar, JRE 25 para ejecutar, usuario sin privilegios,
    `HEALTHCHECK`).
  - `.github/workflows/backend.yml`: JDK 25 (Temurin), caché de Maven, `./mvnw -B verify` y JaCoCo con
    umbral del 85 % de líneas (el umbral se activa en cuanto haya código de dominio; en S01 se
    configura pero se excluyen las clases de arranque).
  - `.gitignore`, `.editorconfig`, `.env.example`, `CHANGELOG.md` con la sección «sin publicar».
- No incluye: login (S04), entidades de negocio (S05+), frontend (S02).

## Diseño
- Clase principal `es.mananta.ManantaApplication`.
- `application.yaml`: `spring.jpa.open-in-view=false`, `spring.jpa.hibernate.ddl-auto=validate`,
  zona horaria JDBC `UTC`, `server.forward-headers-strategy=framework`, Actuator expone solo
  `health` e `info` (y `prometheus` más adelante).
- Clase base de pruebas de integración `PruebaIntegracion` con un contenedor PostgreSQL 18
  compartido (`@ServiceConnection`).

## Pruebas obligatorias
- Arranque del contexto con PostgreSQL 18 real y Flyway aplicado.
- `/actuator/health` → 200 sin autenticación; cualquier otra ruta → 401/403.
- `/swagger-ui` disponible en `dev` y **no** en `prod`.
- Reglas ArchUnit en verde.

## Amenazas (STRIDE breve)
- Divulgación: Swagger o Actuator expuestos en producción → solo en `dev`, prueba que lo verifica.
- Manipulación: secretos en el repo → `.env.example` sin valores, escaneo de secretos en CI
  (gitleaks).

## Hecho cuando
- `./mvnw verify` verde en CI con JDK 25.
- La imagen Docker se construye y arranca contra el PostgreSQL de `deploy/dev` (cuando exista S03, o con
  `docker run` de PostgreSQL 18).
- `backlog.md`, `docs/plan/estado.md` y `CHANGELOG.md` actualizados.
