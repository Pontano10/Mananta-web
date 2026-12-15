# S13 · Usuarios de la entidad

**Épica:** E2 · **Depende de:** S09, S12 · **Estado:** pendiente

## Objetivo
Que el Administrador (o quien tenga `ACCESOS:EDITAR`) gestione sin ayuda quién entra en su entidad:
invitar a personas, asignarles uno o varios perfiles, bloquearlas temporalmente y retirarles el acceso,
viendo en un solo listado a los usuarios y las invitaciones pendientes.

## Leer antes
ADR-0003, ADR-0004 · ESPECIFICACION §3 · ARQUITECTURA §3 «Flujo de acceso» y «Entidad activa» ·
fichas S09 y S12 · `InvitacionService`, `MembresiaService`, `FiltroContextoEntidad`.

## Alcance
- Incluye:
  - **Invitar desde la entidad** con la mecánica de S09 (outbox, 7 días, límite por hora, reenviar,
    anular): correo, nombre opcional y uno o varios perfiles (base, cargo o personalizado). «Hermano»
    marcado por defecto.
  - **Listado «Usuarios»**: personas con acceso (nombre, correo, perfiles, estado `ACTIVO` /
    `BLOQUEADO`, desde) y, aparte, invitaciones pendientes, caducadas o fallidas con su estado. Búsqueda
    por nombre o correo y paginación.
  - **Cambiar perfiles** de una persona (lista completa, al menos uno). Se aplica en la siguiente
    petición (los permisos ya se calculan en cada una).
  - **Bloquear y desbloquear** en la entidad: la membresía pasa a `BLOQUEADA`, conserva sus perfiles y
    la persona deja de poder entrar en esa entidad (en las demás sigue igual).
  - **Retirar el acceso**: la membresía pasa a `BAJA` con fecha `hasta` (queda como historial). Para
    volver hay que invitar de nuevo.
  - En ambos casos la sesión de esa persona pierde la entidad en la **siguiente petición** (el filtro ya
    solo admite membresías `ACTIVA`).
  - **Protección del Administrador:** la entidad siempre conserva al menos un Administrador activo. Nadie
    puede quitarse a sí mismo el perfil de Administrador, ni bloquearse ni retirarse a sí mismo.
  - **Solo un Administrador** puede dar o quitar el perfil de Administrador (aunque otro perfil tenga
    `ACCESOS:EDITAR` en la matriz), para que nadie se eleve a sí mismo.
  - Auditoría de cada cambio (perfiles antes/después, bloqueo, desbloqueo, retirada).
  - Pantalla «Usuarios» en Gestión, adaptable a móvil, con confirmación en bloquear y retirar. Textos en
    `es.json`.
- No incluye:
  - Vincular el acceso a una **ficha del censo** (el censo llega en S15): `hermano_id` sigue nulo y se
    podrá elegir la ficha al invitar cuando exista.
  - Tocar auth-server al bloquear o retirar: la cuenta y su rol genérico `hermano` siguen, porque la
    persona puede pertenecer a otras entidades. Mananta decide el acceso.
  - Anotaciones de permiso en todos los endpoints y guardas de ruta (S14).

## Diseño
- Migración `V12__usuarios_entidad.sql`: el CHECK de `membresia.estado` admite `BLOQUEADA`; columnas
  `motivo` (≤ 500, opcional) y `cambiado_por`; índice `(entidad_id, estado)` para el listado.
- `EstadoMembresia` gana `BLOQUEADA`. `UsuariosEntidadService` en `acceso` trabaja siempre sobre la
  entidad activa del contexto; la membresía se busca por `id` **y** `entidad_id` (404 si es de otra).
- API (leer: `ACCESOS:VER`; cambiar: `ACCESOS:EDITAR`):
  - `GET /api/entidad/usuarios?buscar=&pagina=` → personas con acceso.
  - `PUT /api/entidad/usuarios/{membresiaId}/perfiles` → `{perfiles: [códigos]}`.
  - `POST /api/entidad/usuarios/{membresiaId}/bloquear` (`{motivo}`), `…/desbloquear`.
  - `DELETE /api/entidad/usuarios/{membresiaId}` → retirar acceso.
  - `GET|POST /api/entidad/invitaciones`, `POST …/{id}/reenviar`, `DELETE …/{id}` (anular).
- Errores: `404 no_encontrado`, `409 ultimo_administrador`, `409 accion_sobre_si_mismo`,
  `403 solo_administrador`, `409 invitacion_duplicada`, `409 ya_tiene_acceso` (invitar a quien ya es
  usuario activo), `422 validacion`, `429 demasiadas_peticiones`.
- Concurrencia: la comprobación del último Administrador bloquea las membresías de la entidad
  (`FOR UPDATE`) para que dos Administradores no se retiren a la vez el uno al otro.

## Pruebas obligatorias
- Migración (Testcontainers, PostgreSQL 18) con `BLOQUEADA`.
- Autorización: sin `ACCESOS:VER` no se lista (403); con `VER` sin `EDITAR` no se cambia (403).
- Acceso cruzado: el Administrador de A no lista, cambia, bloquea ni retira una membresía de B
  adivinando su id (404), ni anula sus invitaciones.
- Retirar o bloquear: la siguiente petición de esa persona ya no tiene la entidad activa; desbloquear
  la devuelve con sus perfiles.
- Último Administrador y acciones sobre uno mismo (409); quitar Administrador sin serlo (403).
- Dos Administradores retirándose a la vez: queda uno.
- Cambio de perfiles: se aplica en la siguiente petición.
- Frontend: servicio y componente; e2e del flujo (invitar, cambiar perfiles, bloquear, retirar).

## Amenazas (STRIDE breve)
- **Elevación:** darse Administrador con `ACCESOS:EDITAR` → solo un Administrador lo da o lo quita.
  Tocar membresías de otra entidad → búsqueda filtrada por entidad (404).
- **Denegación:** dejar la entidad sin Administrador → regla del último Administrador con bloqueo.
- **Repudio:** cada cambio auditado con quién, a quién y antes/después.
- **Divulgación:** el listado solo muestra nombre y correo de la propia entidad; enumeración por id
  imposible (UUID y 404 igual que inexistente).

## Hecho cuando
Retirar el acceso cierra la sesión de esa persona en esa entidad en la siguiente petición; un
Administrador no puede quitarse a sí mismo el último perfil de Administrador; el Administrador invita a
una persona con «Hermano» y un cargo, y al entrar tiene los permisos sumados de ambos.
