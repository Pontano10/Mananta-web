# Mananta web

Aplicación multientidad para la gestión de **corporaciones bíblicas** de Puente Genil y **cofradías**:
censo de hermanos, secretaría (convocatorias, actas y documentos), tesorería (cuotas, recibos, remesas
SEPA, contabilidad y proveedores), tablón, calendario, reservas de la sede y portal del hermano.

**Estado:** en diseño. Todavía no hay código; el trabajo empieza por el *slice* S01 del
[backlog](backlog.md).

## Tecnología

Java 25 · Spring Boot 4.1 · PostgreSQL 18 + Flyway · Angular · identidad con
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
| [docs/plan/estado.md](docs/plan/estado.md) | Dónde está el trabajo ahora |
| [CLAUDE.md](CLAUDE.md) | Reglas permanentes para el desarrollo con IA |
| [docs/PREGUNTAS.md](docs/PREGUNTAS.md), [docs/PREGUNTAS_2.md](docs/PREGUNTAS_2.md) | Respuestas que fijan los requisitos |

## Forma de trabajo con Claude Code

| Comando | Qué hace |
|---|---|
| `/siguiente-slice [Sxx]` | Implementa el siguiente *slice* desbloqueado (o el indicado) y abre su PR |
| `/refinar-slice Sxx` | Escribe la ficha detallada de un *slice* sin implementarlo |
| `/estabilizar` | Verificación completa y revisión con los subagentes antes de desplegar |
