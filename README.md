# Mananta web

Aplicación multientidad para la gestión de **corporaciones bíblicas** de Puente Genil y **cofradías**:
censo de hermanos, secretaría (convocatorias, actas y documentos), tesorería (cuotas, recibos, remesas
SEPA, contabilidad y proveedores), tablón, calendario, reservas de la sede y portal del hermano.

**Estado:** en desarrollo. Hecho: S01 (esqueleto del backend), S02 (esqueleto del frontend) y S03 (entorno de
desarrollo). Ver [backlog](backlog.md) y
[estado](docs/plan/estado.md).

## Entorno de desarrollo

Un comando levanta PostgreSQL 18, S3 (SeaweedFS), Mailpit y auth-server con la aplicación `MANANTA`
ya configurada. Detalles, usuarios de prueba y cómo empezar de cero en
[docs/DESARROLLO.md](docs/DESARROLLO.md).

```bash
scripts/dev.sh            # en Windows: pwsh scripts/dev.ps1
scripts/dev-comprobar.sh  # prueba de humo, con inicio de sesión real
```

## Backend

Requisitos: JDK 25 y Docker (las pruebas usan PostgreSQL 18 con Testcontainers).

```bash
cd backend
./mvnw verify          # compila, pruebas, reglas de arquitectura y cobertura mínima
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # con el entorno de desarrollo levantado
```

En el perfil `dev`, la documentación de la API está en `http://localhost:8080/swagger-ui.html`.

## Frontend

Requisitos: Node 26 (versión en `frontend/.node-version`).

```bash
cd frontend
npm ci
npm start              # http://localhost:4200, con /api hacia el backend en localhost:8080
npm run verificar      # formato, lint, textos sin traducir, pruebas, build y e2e
```

## Tecnología

Java 25 · Spring Boot 4.1 · PostgreSQL 18 + Flyway · Angular 22 + Material · identidad con
[auth-server](https://github.com/Pontano10/auth-server) · correo con
[sendmail](https://github.com/Pontano10/sendmail) · Docker Compose (VPS), preparado para AWS.

## Documentación

| Documento | Contenido |
|---|---|
| [docs/ESPECIFICACION.md](docs/ESPECIFICACION.md) | Qué hace la aplicación |
| [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md) | Cómo está construida |
| [docs/adr/](docs/adr/README.md) | Decisiones de arquitectura |
| [backlog.md](backlog.md) | Épicas y *slices*, en orden |
| [docs/slices/](docs/slices/README.md) | Prompt detallado de cada *slice* |
| [docs/DESARROLLO.md](docs/DESARROLLO.md) | Preparar el equipo y levantar el entorno local |
| [docs/plan/estado.md](docs/plan/estado.md) | Dónde está el trabajo ahora |
| [CLAUDE.md](CLAUDE.md) | Reglas permanentes para el desarrollo con IA |
| [docs/PREGUNTAS.md](docs/PREGUNTAS.md), [docs/PREGUNTAS_2.md](docs/PREGUNTAS_2.md) | Respuestas que fijan los requisitos |

## Forma de trabajo con Claude Code

| Comando | Qué hace |
|---|---|
| `/siguiente-slice [Sxx]` | Implementa el siguiente *slice* desbloqueado (o el indicado) y abre su PR |
| `/refinar-slice Sxx` | Escribe la ficha detallada de un *slice* sin implementarlo |
| `/estabilizar` | Verificación completa y revisión con los subagentes antes de desplegar |
