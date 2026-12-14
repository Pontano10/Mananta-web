# Estado — punto de reanudación

**Actualizado:** 2026-12-14

**Hecho:** documentación inicial (especificación, arquitectura, ADR 0001–0006, backlog, fichas S01–S11);
**S01–S09** (esqueletos, login BFF, multientidad, ficheros y correo, auditoría y cifrado, alta de
entidades, Administrador e invitaciones) y la estabilización previa a S10, todo en `main` (#8–#12).
**S10** configuración de la entidad (V9): `/api/entidad/configuracion` para el Administrador (datos,
`Reply-To`, logotipo, colores, IBAN enmascarado, acreedor SEPA, ejercicio), módulos opcionales
Reservas/Donativos/Facturación con `404` en su API y fuera del menú, `@RequierePermiso` en marcha con
los permisos fijos del Administrador, tema y logotipo en `/api/yo`, pantalla «Configuración». PR
pendiente de revisión.

**Siguiente:** S11 (terminología por tipo) y S12 (matriz de permisos: sumar la matriz a
`MembresiaService.permisosEfectivos` y declarar Reservas/Donativos/Facturación en ella).

**Pendiente del responsable:** D-1, D-2, D-3 (`ESPECIFICACION.md` §11) y las decisiones de S09 en
`decisiones-por-defecto.md` (cliente de máquina propio, bloqueo por usuario).

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`,
S03). La regla «endpoint sin permiso declarado rompe la build» aún no existe como prueba de arquitectura.
