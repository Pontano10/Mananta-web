# S22 · Calendario

**Épica:** E4 · **Depende de:** S11, S14 (y S13, S20) · **Estado:** hecho

## Objetivo
Que Secretaría (o quien tenga `CALENDARIO:EDITAR`) apunte los **eventos** de la entidad (cultos,
juntas, salidas, convivencias…) con su tipo de acto, fecha, hora y lugar, y que cada hermano los vea
en su portal en vista de **mes, semana o lista**, cómoda en el móvil. Un evento **«solo cargos»** no
lo ve un hermano sin cargo.

## Leer antes
ESPECIFICACION §5 (portal: calendario) y §6 (publica Secretaría) · ARQUITECTURA §5 (permisos,
terminología, cargos y actos) · fichas S11 (`tipo_acto`, `TiposActoService`, borrado físico de actos),
S13 (membresías y perfiles), S14 (`@RequierePermiso`, `@SoloSesion`), S20 (portal, «quién soy» desde
la sesión) y S21 (portal-inicio con tarjetas, patrón de visibilidad evaluada en la consulta).

## Alcance
- Incluye:
  - **Evento:** título (≤ 150), **tipo de acto** opcional (de los actos propios de S11; sin tipo se
    muestra «Otro»), **inicio** y **fin** (fecha y hora, o **todo el día**; puede durar varios días,
    p. ej. un triduo o la Semana Santa), **lugar** (≤ 200, opcional; por defecto vacío, con atajo
    «En el cuartel / casa hermandad» según el tipo de entidad) y **descripción** en texto sin formato
    (≤ 2.000, opcional; respeta saltos de línea).
  - **Visibilidad:** `TODOS` (por defecto) o `SOLO_CARGOS`. «Con cargo» = la membresía activa de la
    persona en la entidad tiene **algún perfil distinto de Hermano** (Administrador, Presidencia,
    Tesorería, Secretaría, un cargo o un perfil personalizado). Se evalúa **al consultar** con los
    perfiles de la sesión: quien recibe un cargo después pasa a verlo y quien lo pierde deja de verlo.
  - **Cancelar** un evento: sigue visible, tachado y con la etiqueta «Cancelado» (los hermanos se
    enteran de que no se celebra); se puede **reactivar**. **Borrar** (con confirmación) lo elimina.
  - **Gestión** (`/gestion/calendario`): vistas mes, semana y lista con todos los eventos (también
    los «solo cargos», marcados), crear, editar, cancelar/reactivar y borrar. Pulsar un día vacío en
    la vista de mes abre el alta con esa fecha.
  - **Portal** (`/portal/calendario` y `/portal/calendario/{id}`): las mismas tres vistas con los
    eventos que me corresponden; detalle del evento. Tarjeta **«Próximos eventos»** (3) en el inicio
    del portal.
  - **Componente de calendario propio** (mes / semana / lista) compartido por Gestión y Portal, sin
    librería externa (el bundle inicial ya supera el presupuesto). En móvil (360 px) la vista de mes
    muestra puntos por día y debajo la lista del día elegido; la vista por defecto en móvil es
    **lista**. Navegación anterior / hoy / siguiente; la vista y la fecha van en la URL
    (`?vista=mes&fecha=2027-03-01`) para volver atrás y compartir.
  - **Actos en uso:** desde ahora, borrar un acto propio que tenga eventos da `409 en_uso` (lo dejó
    previsto S11).
  - Fechas mostradas en `Europe/Madrid`, guardadas en UTC; cambios de hora correctos.
  - Textos en `es.json`, terminología por tipo de entidad, WCAG 2.2 AA (la rejilla del mes navegable
    por teclado, con nombre accesible de cada día y su número de eventos).
- No incluye:
  - Eventos repetidos (recurrencia), recordatorios o avisos por correo.
  - Suscripción iCal / exportar a Google o Apple (la especificación la deja para la siguiente versión).
  - Convocatorias en el calendario (S24) y reservas como «ocupado» (S37): el diseño deja preparado el
    origen del evento, pero no se implementa.
  - Visibilidad por selección de perfiles o hermanos (como el tablón); se puede añadir más adelante.
  - Confirmación de asistencia (va con convocatorias, S24).

## Diseño
- **Migración** `V18__calendario_eventos.sql`:
  - `evento` (`id`, `entidad_id`, `titulo`, `tipo_acto_id` nulo → `tipo_acto` con clave compuesta por
    entidad y `ON DELETE RESTRICT`, `inicio` y `fin` `timestamptz` (`fin > inicio`), `todo_el_dia`
    `boolean`, `lugar`, `descripcion`, `visibilidad` `TODOS | SOLO_CARGOS`, `cancelado` `boolean`,
    `creado_por`, `actualizado_por` → `usuario`, `creado`, `actualizado`, `version`). Índice
    `(entidad_id, inicio)` y `(entidad_id, fin)` para la consulta por rango (solapamiento).
  - Un evento «todo el día» guarda `inicio` = 00:00 Madrid del primer día y `fin` = 00:00 Madrid del
    día siguiente al último.
- **Backend** (paquete `calendario`): `Evento extends EntidadScoped`, `EventosService` (gestión),
  `CalendarioPortalService` (vista del hermano). La API recibe **fecha y hora locales** (`fechaInicio`,
  `horaInicio` nula si todo el día, `fechaFin`, `horaFin`) y el servidor convierte con
  `Europe/Madrid`; responde con las fechas locales y los instantes. Para saber si tengo cargo pide a
  `acceso` los perfiles de la membresía de la sesión por su servicio (ArchUnit). `TiposActoService.borrar`
  comprueba si el acto está en uso.
- **API:**
  | Método y ruta | Permiso | Errores |
  |---|---|---|
  | `GET /api/calendario/eventos?desde=&hasta=` (rango ≤ 100 días) | `CALENDARIO:VER` | 422 `validacion` (rango) |
  | `GET /api/calendario/eventos/{id}` | `CALENDARIO:VER` | 404 |
  | `POST /api/calendario/eventos` · `PUT …/{id}` | `CALENDARIO:EDITAR` | 404, 422 `validacion` (título, fin ≤ inicio, duración > 31 días, acto de otra entidad o inexistente, textos largos) |
  | `POST …/{id}/cancelar` · `POST …/{id}/reactivar` | `CALENDARIO:EDITAR` | 404, 409 `estado_no_valido` |
  | `DELETE /api/calendario/eventos/{id}` | `CALENDARIO:EDITAR` | 404 |
  | `GET /api/calendario/tipos-acto` (para el formulario) | `CALENDARIO:VER` | — |
  | `DELETE /api/entidad/actos/{id}` (cambia) | como en S11 | + 409 `en_uso` |
  | `GET /api/portal/calendario?desde=&hasta=` · `GET /api/portal/calendario/{id}` | `@SoloSesion` | 409 `sin_entidad_activa`, 404, 422 |
  | `GET /api/portal/calendario/proximos` (3, para la tarjeta) | `@SoloSesion` | 409 `sin_entidad_activa` |
  Escrituras respetan `SOLO_LECTURA`. En el portal, un evento «solo cargos» sin tener cargo o de otra
  entidad da el **mismo 404** que uno inexistente (sin enumeración). El portal no depende de la matriz:
  cualquier persona con membresía activa ve los eventos `TODOS`.
- **Auditoría:** `evento.crear`, `evento.editar`, `evento.cancelar`, `evento.reactivar`,
  `evento.borrar`. Las lecturas no se auditan.
- **Frontend:** `shared/calendario` (componente mes / semana / lista, accesible, sin dependencias),
  `features/gestion/calendario` (vista + formulario de evento con confirmaciones),
  `features/portal/calendario` (vista + detalle), tarjeta en `portal-inicio` y entrada de menú
  «Calendario» en Gestión y Portal. Estados vacío/carga/error.

## Pruebas obligatorias
- **El «hecho cuando»:** un evento `SOLO_CARGOS` no aparece a un hermano sin cargo (ni en el rango,
  ni en «próximos», ni por id → 404); sí a quien tiene un cargo o perfil base distinto de Hermano. Al
  darle un cargo pasa a verlo; al quitárselo deja de verlo.
- **Acceso cruzado entre entidades:** con membresía en A y B, el portal de A no muestra eventos de B;
  un usuario de A no lee, edita, cancela ni borra eventos de B (404) ni usa un tipo de acto de B (422).
- Rango y fechas: eventos que empiezan antes del rango y acaban dentro aparecen; todo el día y varios
  días; cambio de hora de marzo y octubre (un evento a las 02:30 del día del cambio); límite de 100 días.
- Validaciones (título, fin ≤ inicio, más de 31 días, longitudes), cancelar dos veces → 409,
  `SOLO_LECTURA` → 409.
- Borrar un acto con eventos → `409 en_uso`; sin eventos, se borra como antes.
- Autorización: sin `CALENDARIO:VER` no lista en Gestión; con `VER` sin `EDITAR` no escribe.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- Migración (Testcontainers, PostgreSQL 18).
- Frontend: servicios, componente de calendario (cálculo de la rejilla, semana empezando en lunes,
  navegación y teclado), formulario, portal; `rutas-protegidas`; e2e: Secretaría crea un evento «solo
  cargos» y otro para todos → un hermano sin cargo ve solo el segundo; vistas mes/semana/lista en 360
  px. axe sin infracciones.

## Amenazas (STRIDE breve)
- **Revelación / IDOR:** ver eventos «solo cargos» o de otra entidad cambiando el id o el rango → la
  visibilidad se evalúa en la consulta con los perfiles de la sesión; 404 uniforme.
- **Manipulación:** descripción y lugar se guardan como texto y se pintan escapados (sin HTML); el
  tipo de acto se valida contra la entidad activa.
- **Repudio:** auditoría de crear, editar, cancelar, reactivar y borrar.
- **Denegación de servicio:** rango de consulta acotado (100 días) y duración de evento acotada.
- **Elevación:** escribir exige `CALENDARIO:EDITAR`; el portal exige membresía activa en la entidad
  activa y nunca acepta la entidad ni los perfiles del navegador.

## Hecho cuando
- Un evento `SOLO_CARGOS` no aparece a un hermano sin cargo (prueba automática, también entre
  entidades).
- Vistas de mes, semana y lista funcionan en Gestión y Portal y se usan en móvil (360 px).
- CI verde con cobertura ≥ 85 %, textos en `es.json`, documentación y backlog al día.
