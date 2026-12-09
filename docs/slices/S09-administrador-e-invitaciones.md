# S09 · Alta del Administrador e invitaciones

**Épica:** E1 · **Depende de:** S07, S08 · **Estado:** pendiente

## Objetivo
Que el SuperAdmin invite al Administrador de una entidad y que este entre y vea solo su entidad; dejar
lista la mecánica de invitación que reutilizará S13 para el resto de usuarios.

## Leer antes
ARQUITECTURA §3 («Flujo de acceso de una persona») · ADR-0001 · auth-server:
`docs/ADMINISTRACION_POR_MAQUINAS.md` (Personas, invitaciones, `allowExisting`),
`docs/EVENTOS_DE_USUARIO.md`, `libs/auth-rs-lib/README.md` (`MachineAdminClient`).

## Alcance
- Incluye:
  - Dependencia `es.construk.security:auth-rs-lib` (Maven Central) y `MachineAdminClient`
    configurado con el cliente `mananta-maquina`.
  - Migración `acceso_pendiente` (`EntidadScoped`: `email` normalizado, `hermano_id` nulo, perfiles,
    `invitacion_id` de auth-server, `estado` `PENDIENTE|ACEPTADO|ANULADO|CADUCADO`, `creado_por`,
    fechas).
  - Servicio `Invitaciones`: crear (llama a `POST /provision/apps/MANANTA/invitations` con
    `role=hermano`, `allowExisting=true` y `displayName`), reenviar (anula y crea), anular, y
    reintentos ante `429`/`502` mediante outbox.
  - Vinculación en el login: si el usuario no tiene membresía en una entidad con acceso pendiente para
    su **correo verificado** (`email_verified=true`), se crean la membresía y sus perfiles y el
    acceso pasa a `ACEPTADO`. Sin correo verificado, no se vincula nada.
  - En la ficha de entidad del SuperAdmin: «Invitar Administrador» y lista de invitaciones con su
    estado.
  - Webhook `POST /api/integracion/auth/eventos`: verificación de firma, idempotencia por `id`,
    orden por `timeMs`. `user.blocked`/`user.deleted` → cerrar sesiones y desactivar membresías del
    usuario; `user.unblocked` → reactivar solo lo que se desactivó por ese motivo;
    `user.email_changed` → actualizar `usuario.email`.
- No incluye: pantalla de usuarios de la entidad (S13).

## Pruebas obligatorias
- Invitación con auth-server simulado: se envía `role=hermano` y nunca un rol de administración.
- Una persona que entra con otro correo no recibe la membresía.
- Correo no verificado → no se vincula.
- Webhook con firma inválida → `401`; evento repetido → sin efecto; desordenado → se aplica el más
  reciente.
- El Administrador invitado solo ve su entidad (kit de acceso cruzado).

## Amenazas (STRIDE breve)
- Suplantación: aprovechar una invitación ajena → vinculación solo por correo verificado igual al del
  acceso pendiente.
- Elevación: la máquina de Mananta da roles globales → solo `hermano`; los perfiles viven en Mananta.
- Divulgación: enumerar correos con el endpoint de invitar → solo accesible al SuperAdmin y al
  Administrador de la entidad, con límite de frecuencia.

## Hecho cuando
- En el entorno de desarrollo, el SuperAdmin crea una entidad, invita a su Administrador, el correo
  llega a Mailpit, la persona crea su cuenta en auth-server y entra en Mananta en su entidad.
