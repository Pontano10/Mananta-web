# Estado — punto de reanudación

**Actualizado:** 2026-12-23 (S44 en revisión)

**Hecho:** documentación inicial, fichas S01–S44, S49 y S50; **S01–S43**, **S49**, **S50** y las estabilizaciones
(antes de S10, de E6 a E10), todo en `main` (#8–#55). Épicas E3–E10 completas. S43 VeriFactu (#55) **apagado**.

**En curso:** S44 RGPD (`V44`), en PR por revisar. Textos legales de partida en `docs/legal/` (revisar con asesor).
**Siguiente:** S45 despliegue en VPS.

**Pendiente del responsable:** confirmar las decisiones de S44 y S43; datos de Mananta como acreedor en
`/plataforma/cobros` y el mandato de cada entidad; D-1, **D-2**, D-3, **D-4** (caracteres, versión pain.008,
antelación, BIC —hoy `NOTPROVIDED`— y RCUR tras un FRST devuelto); probar la restauración de una copia antes de cobrar
con datos reales; revisar las categorías PGC de S33; un contacto de Mananta para el aviso de impago y como encargado
(`MANANTA_PRIVACIDAD_ENCARGADO_CONTACTO`); régimen fiscal de cada entidad antes de certificados y modelo 182.

**Riesgos:** en la nube auth-server no compila dentro de Docker por el proxy (ver `deuda-pruebas.md`, S03).
El bundle inicial supera el presupuesto (658 kB > 600 kB): aviso. `MANANTA_URL_PUBLICA` es obligatoria para enlaces.
`V32` crea la extensión `btree_gist`: el rol de Flyway necesita permiso en la base del VPS/RDS antes de desplegar.
