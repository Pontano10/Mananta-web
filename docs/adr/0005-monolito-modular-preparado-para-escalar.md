# ADR-0005 · Monolito modular sin estado, preparado para AWS

**Estado:** Aceptada · **Fecha:** 2026-12-09

## Contexto
Despliegue inicial en un VPS con Docker Compose, con la posibilidad de pasar a AWS (ECR, ECS, S3, RDS,
balanceador, WAF) si crece el número de usuarios (PREGUNTAS.md, pregunta 5). El equipo es pequeño.

## Decisión
- Un **monolito modular**: un backend con paquetes por dominio y dependencias entre módulos
  controladas con ArchUnit; un frontend.
- **Sin estado en memoria:** sesión en PostgreSQL, tareas programadas con bloqueo en BD (ShedLock),
  ficheros en almacenamiento S3 (SeaweedFS en el VPS), correo con outbox en BD.
- Toda la configuración por **variables de entorno**; imágenes Docker inmutables.
- Migraciones con Flyway al arrancar, solo aditivas en la misma versión para permitir despliegues
  sin parada más adelante.

## Consecuencias
- Pasar a AWS es cambiar dónde se ejecuta (ECS), la base de datos (RDS), el almacenamiento (S3) y los
  secretos (Secrets Manager), sin cambiar el código.
- Si un módulo necesitara escalar por separado, sus fronteras ya están marcadas.

## Alternativas descartadas
- **Microservicios desde el inicio:** coste de operación desproporcionado para el tamaño del
  proyecto.
- **Ficheros en disco local:** impide varias instancias y el paso a S3.
