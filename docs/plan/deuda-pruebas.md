# Deuda de pruebas

Pruebas conocidas que faltan, con su prioridad. Se vacía en cada `/estabilizar`; nada **crítico** puede
quedar aquí antes de un despliegue con datos reales.

| Fecha | Slice | Prueba que falta | Prioridad | Motivo |
|---|---|---|---|---|
| 2026-12-09 | S01 | `docker build` completo en la sesión en la nube | Baja | Maven no confía en el certificado del proxy de la sesión dentro del contenedor. Lo verifica el job `imagen` de la CI (falló por falta de `unzip` en la imagen base; corregido). |
| 2026-12-09 | S01 | Compilación y pruebas con JDK 25 | Alta | La sesión en la nube solo tiene JDK 21; se verificó con `-Djava.version=21`. Lo cubre el job `verificar` de la CI. |
| 2026-12-09 | S03 | Entorno completo (`scripts/dev.sh` + `scripts/dev-comprobar.sh`) en la sesión en la nube | Media | Docker Hub devuelve 429 (Node, Mailpit) y la compilación de auth-server dentro de Docker no confía en el proxy. Probado aquí: compose válido, PostgreSQL, S3 con `s3-init` idempotente, siembra y esquema de auth-server en PostgreSQL 18, y el backend `dev` contra la base. El resto lo cubre la CI `entorno-dev.yml`. |
| 2026-12-09 | S03 | `scripts/dev.ps1` en Windows | Media | No hay PowerShell en la sesión. Pendiente de probar en un equipo Windows. |
| 2026-12-09 | S02 | Navegación con un lector de pantalla real (NVDA, VoiceOver o TalkBack) | Media | Cubierto de forma automática con axe-core, roles y nombres accesibles y pruebas de teclado; falta una pasada manual con lector de pantalla. |
| 2026-12-10 | S04 | Login y salida reales por el BFF contra auth-server (`scripts/dev-comprobar.sh --backend`) | Alta | No se puede levantar auth-server en la sesión en la nube (límite de Docker Hub y certificado del proxy). Las pruebas de integración usan un auth-server simulado con su contrato; el recorrido real lo ejecuta el job `entorno-dev` de la CI en este PR. |
| 2026-12-10 | S04 | Back-Channel Logout enviado por el auth-server real | Media | auth-server solo lo envía por HTTPS a una IP autorizada. Probado con tokens firmados por el servidor simulado; se prueba de verdad al desplegar (S45). |
| 2026-12-10 | S04 | Login, «Salir» y sesión caducada en un navegador real contra el backend | Media | Las e2e del frontend simulan `/api/yo` y `/api/salir`; el backend se prueba con MockMvc. Falta una pasada manual en `http://localhost:4200`. |
| 2026-12-10 | S05 | Cambio de entidad en un navegador real contra el backend | Media | Backend probado con MockMvc y PostgreSQL 18 real (Testcontainers); frontend con e2e que simulan `/api/yo` y `/api/yo/entidad-activa`. Falta una pasada manual en `http://localhost:4200` con dos entidades. |
| 2026-12-10 | S05 | Prueba con JDK 25 del filtro de Hibernate y del kit | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-11 | S07 | Correo de prueba visto en Mailpit del entorno `deploy/dev` con el backend real (`POST /api/dev/correo-prueba`) | Media | En dev no hay entidades hasta S08 (el endpoint responde `409 sin_entidad_activa`). Probado con Mailpit y SeaweedFS reales en Testcontainers (`CorreoPruebaDevIT`, `CorreoIT`, `FicherosIT`). Añadirlo a `scripts/dev-comprobar.sh --backend` en S08. |
| 2026-12-11 | S07 | Envío real con SMTP con STARTTLS y autenticación, y S3 de AWS | Media | Probado con Mailpit (sin TLS) y SeaweedFS. Se prueba al desplegar (S45). |
| 2026-12-11 | S07 | Compilación y pruebas de S07 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-11 | S06 | Usuario de BD de la aplicación sin permisos de `UPDATE`/`DELETE`/`TRUNCATE` sobre `auditoria` | Media | Hoy lo impiden los disparadores (probado en `AuditoriaIT`). El `REVOKE` al rol de la aplicación se hace al preparar el despliegue (S45). |
| 2026-12-11 | S06 | Logs JSON (ECS) en `prod` con el campo `peticion` | Baja | Solo configuración (`application-prod.yaml`); el MDC y la ausencia de cabeceras sí están probados (`FiltroPeticionIT`). Comprobarlo al arrancar la imagen en S45. |
| 2026-12-11 | S06 | Compilación y pruebas de S06 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
| 2026-12-14 | S09 | Recorrido completo en `deploy/dev`: el SuperAdmin invita, el correo llega a Mailpit, la persona crea su cuenta en auth-server y entra en su entidad | Alta | auth-server no se levanta en la sesión en la nube. Probado con PostgreSQL, SeaweedFS y Mailpit reales (Testcontainers) y un auth-server simulado con el contrato de `/provision` y del webhook. Pasada manual pendiente. |
| 2026-12-14 | S09 | Webhook enviado por el auth-server real | Media | auth-server solo lo envía por HTTPS a una IP autorizada; probado con avisos firmados por las pruebas (`EventosAuthIT`). Se prueba al desplegar (S45). |
| 2026-12-14 | S09 | Compilación y pruebas de S09 con JDK 25 | Alta | Probado aquí con JDK 21 (`-Djava.version=21`); lo cubre el job `verificar` de la CI. |
