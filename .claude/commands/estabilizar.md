---
description: Hito de estabilización — verificación completa, revisores, deuda de pruebas (antes de desplegar)
---
Hito de estabilización según CLAUDE.md §6 y §10 (alcance opcional: $ARGUMENTS). No despliega nada.

1. Actualiza con `main` y marca «estabilización en curso» en `docs/plan/estado.md`.
2. Ejecuta la verificación completa: `./mvnw verify` en `backend/`, `npm run lint`, `npm test` y
   `npm run build` en `frontend/`, y los e2e si existen. Si el entorno no tiene JDK 25 o Docker, lee
   los resultados de la CI. Filtra la salida a fallos y cifras.
3. Corrige fallos y sube cobertura priorizando `docs/plan/deuda-pruebas.md`. El umbral de cobertura no
   se baja. Nunca desactives una prueba.
4. Lanza en paralelo los subagentes `revisor-seguridad` y `revisor-tecnico` (y `revisor-ux` si hubo
   cambios de interfaz) sobre los cambios desde el último hito. Corrige lo grave y lo medio; lo menor,
   al backlog o a la deuda.
5. Antes de un despliegue con datos reales: comprueba que la copia de seguridad se restaura.
6. Actualiza `CHANGELOG.md` y `estado.md`. Un PR agrupado. Respuesta en ≤ 15 líneas: cifras, hallazgos
   corregidos, pendientes y si recomiendas desplegar.
