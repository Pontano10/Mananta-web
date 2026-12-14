# Estado — punto de reanudación

**Actualizado:** 2026-12-14

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S10** (esqueletos, login BFF, multientidad, ficheros y correo, auditoría y cifrado, alta de
entidades, Administrador e invitaciones, configuración de la entidad) y la estabilización previa a
S10, todo en `main` (#8–#13).
**S11** terminología por tipo (V10): cargos editables (`/api/entidad/cargos`) y actos propios
(`/api/entidad/actos`, tabla `tipo_acto` con seis actos iniciales), nombre propio de la sede en la
configuración y en `/api/yo`, *pipe* `termino` con claves por tipo en `es.json`, pantalla «Cargos y
actos» y script de CI contra términos escritos a mano. PR pendiente de revisión.

**Siguiente:** S12 (matriz de permisos: sumar la matriz a `MembresiaService.permisosEfectivos`, dar
permisos a los cargos y declarar Reservas/Donativos/Facturación en ella).

**Pendiente del responsable:** D-1 (lista definitiva de actos; hoy, la genérica editable), D-2, D-3
(`ESPECIFICACION.md` §11) y las decisiones de S09 en `decisiones-por-defecto.md` (cliente de máquina
propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). La regla «endpoint sin permiso declarado rompe la build» aún no existe como prueba de arquitectura.
