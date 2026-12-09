# ADR-0001 · auth-server gestiona solo la identidad

**Estado:** Aceptada · **Fecha:** 2026-12-09

## Contexto
Mananta usa una instancia propia de auth-server (`Pontano10/auth-server`). Hay que decidir dónde vive
la pertenencia de cada persona a cada entidad y sus perfiles. auth-server ofrece grupos (con modo
multigrupo para elegir entidad al entrar) y roles por aplicación.

Limitaciones encontradas:
- Los roles directos de una persona en auth-server valen para todas sus entidades: no permiten «Tesorero
  en A y solo hermano en B».
- Una aplicación puede ser propietaria de **200 grupos** como máximo (`MAX_GROUPS_PER_APP`, fijo en el
  código), lo que limitaría Mananta a 200 entidades.
- Una invitación no añade a la persona a un grupo: haría falta un segundo paso tras aceptarla.
- El responsable pidió (PREGUNTAS.md, pregunta 6) que cada usuario tenga asignadas sus entidades y que
  las tablas se relacionen para ver solo esas.

## Decisión
- auth-server gestiona la **identidad**: cuenta, contraseña, MFA, recuperación, verificación de correo e
  invitaciones. Roles de la aplicación `MANANTA`: `hermano` (acceso genérico) y `superadmin`.
- Mananta gestiona en su base de datos las **membresías** (persona ↔ entidad) y los **perfiles** de
  cada membresía.
- Las personas llegan por invitación de la API de máquina (`role=hermano`, `allowExisting=true`) y se
  vinculan en su primer login por **correo verificado**.
- El selector y el cambio de entidad son de Mananta (sesión del servidor), no del modo multigrupo.

## Consecuencias
- Sin límite de entidades impuesto por auth-server y sin tokens que crezcan con el número de
  entidades.
- Mananta asume la responsabilidad del aislamiento (ADR-0003) y de la matriz de permisos (ADR-0004).
- El login no muestra la marca de cada entidad; si se quiere, se puede usar más adelante «Marcas de
  entidad en el login» de auth-server (P2.30) sin cambiar este modelo.
- Bloqueos y borrados de cuenta llegan por el webhook de eventos de usuario.

## Alternativas descartadas
- **Grupos de auth-server como entidades:** límite de 200, roles globales y alta en dos pasos.
- **Perfiles como roles de auth-server con prefijo de entidad** (`tesoreria@cofradia-x`): catálogo de
  roles inmanejable y cambios de permisos que dependerían del portal de auth-server.
