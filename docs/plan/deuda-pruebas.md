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
| 2026-12-11 | S06 | Suite con JDK 25 (auditoría, cifrado, logs) | Alta | Probado aquí con JDK 21 (`-Djava.version=21`) y PostgreSQL 18 real: 118 pruebas en verde, cobertura 94,9 %. Lo cubre el job `verificar` de la CI. |
| 2026-12-11 | S06 | Permisos del usuario de BD de producción sobre `auditoria` (`SELECT, INSERT`) | Media | La inmutabilidad está probada con el disparador; los usuarios separados (propietario y aplicación) se crean en el despliegue (S45). |
| 2026-12-11 | S06 | Claves generadas por `scripts/dev.ps1` | Baja | No hay PowerShell en la sesión; `scripts/dev.sh` comprobado con `bash -n`. |
| 2026-12-11 | S06 | Logs JSON del backend arrancado con el perfil `prod` | Baja | Probado configurando Logback como Spring Boot con `logging.structured.format.console=ecs`; falta ver el contenedor real (S45). |
