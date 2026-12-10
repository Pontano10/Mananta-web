# Estado — punto de reanudación

**Actualizado:** 2026-12-10

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01** esqueleto del backend (Boot 4.1.3, Flyway, seguridad que deniega por defecto, `ProblemDetail`,
ArchUnit, CI); **S02** esqueleto del frontend (Angular 22, Material, i18n, layout accesible, e2e con
axe); **S03** entorno de desarrollo (`scripts/dev.sh`, prueba de humo `scripts/dev-comprobar.sh`);
**S04** login con auth-server por el BFF: código + PKCE, sesión de 8 h en PostgreSQL (`MANANTA_SESION`
`HttpOnly`/`Secure`/`SameSite=Lax`, rotación al entrar), CSRF, `usuario` por `sub`, `/api/yo`,
`/api/salir` (cierra también en auth-server), Back-Channel Logout con `jti` y «Salir» en el frontend.
Backend: 43 pruebas, cobertura 96 %. Frontend: 47 unitarias y 10 e2e.

**En curso:** nada. **Siguiente:** S05 (núcleo multientidad; depende de S04).

**Decisiones pendientes del responsable:** D-1 actos propios por tipo, D-2 formato de devoluciones del
banco, D-3 dominio (`docs/ESPECIFICACION.md` §11). Confirmar las de `decisiones-por-defecto.md`.

**Riesgos:** la sesión en la nube solo tiene JDK 21 y no puede levantar auth-server (Docker Hub y
proxy): JDK 25, `docker build`, el entorno de S03 y el login real de S04 (`dev-comprobar.sh --backend`)
los verifica la CI. El Back-Channel Logout real se prueba al desplegar (S45). Ver `deuda-pruebas.md`.
