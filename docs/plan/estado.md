# Estado — punto de reanudación

**Actualizado:** 2026-12-15

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S12);
**S01–S11** y la estabilización previa a S10, todo en `main` (#8–#14).
**S12** matriz de permisos (V11): `permiso_perfil`, perfiles personalizados, permisos efectivos =
fijos del Administrador + máximo de la matriz (sin caché, en cada petición), API
`/api/entidad/permisos` y `/api/entidad/perfiles-personalizados` con `ACCESOS`, pantalla «Permisos»
(tabla / tarjetas en móvil) y módulos opcionales que piden además `VER`. PR pendiente de revisión.

**Siguiente:** S13 (usuarios de la entidad: dar acceso, asignar varios perfiles, retirar y bloquear).
Hasta S13 nadie puede recibir un cargo o perfil personalizado por pantalla.

**Pendiente del responsable:** D-1 (lista definitiva de actos), D-2, D-3 (`ESPECIFICACION.md` §11) y
las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). La regla «endpoint sin permiso declarado rompe la build» llega con S14. Tablón, Censo, etc. aún
no tienen API: sus permisos se guardan pero no protegen nada hasta sus épicas.
