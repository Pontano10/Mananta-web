# S20 · Portal: inicio y mis datos

**Épica:** E4 · **Depende de:** S13, S15 (y S16, S17) · **Estado:** pendiente

## Objetivo
Que cada hermano con acceso entre en **su portal**, vea un inicio con lo que le afecta, consulte **su
propia ficha** y la de los hermanos **de los que es pagador**, y pida a Secretaría que le corrija datos
sin tener que llamar a nadie. Es el primer *slice* con permisos «solo lo mío» (por registro).

## Leer antes
ESPECIFICACION §3 (perfil Hermano), §5 (portal) y §10 (RGPD) · ARQUITECTURA §5 (permisos, «solo ve lo
suyo») · fichas S15 (ficha, cifrado, IBAN enmascarado), S16 (bajas retiran el acceso), S17 (pagador
sin cadenas, categorías) · `Membresia.hermanoId`, `HermanoService`, `ContextoEntidad`, `SoloSesion`,
`Auditor`, outbox de correo (S07), pantalla `portal` provisional del frontend.

## Alcance
- Incluye:
  - **«Quién soy» en el servidor:** la ficha del hermano sale **siempre** de la membresía activa de la
    sesión en la entidad activa (`membresia.hermano_id`), nunca de un id que mande el navegador.
  - **Inicio del portal** (`/portal`): saludo, tarjeta «Mis datos», tarjeta «Mi familia» (hermanos de
    los que soy pagador, y quién es mi pagador si lo tengo) y estado de mi solicitud de cambio si hay
    una. Las tarjetas de **anuncios, próximos eventos y recibos pendientes** se diseñan en el inicio,
    pero cada una la rellena su *slice* (S21, S22, S32); en S20 no se muestran (nada de «próximamente»
    vacío que confunda).
  - **Mis datos** (`/portal/mis-datos`): número, nombre y apellidos, fecha de alta y antigüedad,
    categoría, correo, teléfono, dirección, fecha de nacimiento, DNI **enmascarado** (4 últimos
    caracteres) e IBAN **enmascarado** (4 últimos), estado del mandato SEPA (vigente / sin mandato,
    sin datos del mandato) y nombre de mi pagador. Solo consulta.
  - **Mis dependientes** (`/portal/familia/{id}`): de cada hermano **activo** cuyo pagador soy yo, datos
    reducidos: número, nombre y apellidos, fecha de alta y antigüedad, categoría y fecha de nacimiento.
    Sin DNI, teléfono, dirección ni IBAN.
  - **Solicitud de cambio de datos** a Secretaría, solo sobre **mi propia ficha**:
    - Campos estructurados: **correo, teléfono y dirección** (vía, código postal, localidad,
      provincia), con las mismas validaciones que la ficha.
    - Un **comentario libre** (≤ 1.000 caracteres) para todo lo demás (nombre, IBAN, datos de un
      dependiente…). El IBAN no va como campo porque cambiarlo exige un mandato nuevo firmado (S17).
    - Como mucho **una solicitud pendiente por hermano**; se puede **anular** mientras esté pendiente.
    - Aviso por correo al hermano (outbox) cuando Secretaría la **aplica** o la **rechaza** (con motivo).
  - **Gestión de solicitudes** (`/gestion/censo/solicitudes`): lista con filtro por estado
    (pendientes primero), detalle con «valor actual → valor propuesto», **Aplicar** (vuelca los campos
    a la ficha por `HermanoService`, auditado como cambio de ficha con origen «solicitud») y
    **Rechazar** con motivo obligatorio. Aviso del número de pendientes en la pantalla Censo.
  - **Sin ficha vinculada:** quien tiene acceso pero no ficha ve en el portal «Tu acceso no está unido
    a tu ficha de hermano; pide a Secretaría que lo vincule» y nada más.
  - Textos en `es.json`, terminología por tipo de entidad, adaptable a móvil (360 px), WCAG 2.2 AA.
- No incluye:
  - Anuncios (S21), calendario (S22), documentos (S23), recibos (S32), reservas (S36–S37).
  - Edición directa de la ficha por el hermano (todo pasa por Secretaría).
  - Solicitudes sobre dependientes como campos estructurados (van en el comentario libre).
  - Aviso por correo a Secretaría de cada solicitud nueva (se ve en Gestión; se valorará en S44).
  - Exportación RGPD de «todos mis datos» y supresión (ET).

## Diseño
- **Migración** `V16__solicitud_cambio_datos.sql`: tabla `solicitud_cambio_datos` (`id`, `entidad_id`,
  `hermano_id` → `hermano`, `solicitado_por` → `usuario`, `correo`, `telefono` y `direccion_*`
  **cifrados** (AES-GCM, S06; nulos = sin cambio), `comentario`, `estado` `PENDIENTE | APLICADA |
  RECHAZADA | ANULADA`, `motivo_rechazo`, `resuelta_por`, `creada_en`, `resuelta_en` en `timestamptz`,
  `version`). Único parcial `(entidad_id, hermano_id) WHERE estado = 'PENDIENTE'` e índice
  `(entidad_id, estado, creada_en)`.
- **Backend:**
  - `acceso.MembresiaService.hermanoDeSesion()` → `Optional<UUID>` de la membresía activa en la
    entidad activa (el portal no lee tablas de acceso).
  - Paquete `censo`: `PortalHermanoService` (mi ficha, mis dependientes, mi pagador) y
    `SolicitudCambioService` + `SolicitudCambioDatos extends EntidadScoped`. El dependiente se busca
    por `id` **y** `entidad_id` **y** `pagador_id = yo` **y** activo; si no cumple, `404` (igual que si
    no existiera, para no revelar nada).
  - **Declaración de permisos:** los endpoints del portal usan `@SoloSesion(motivo = "portal: solo
    datos propios, comprobados por membresía")`; el servicio exige entidad activa (`409
    sin_entidad_activa`) y ficha vinculada (`404 sin_ficha`). No dependen de la matriz: el portal es
    del hermano aunque su perfil no tenga `CENSO:VER`. La gestión de solicitudes usa la matriz.
- **API:**
  | Método y ruta | Permiso | Errores |
  |---|---|---|
  | `GET /api/portal/inicio` | `@SoloSesion` | 409 `sin_entidad_activa` (si no hay ficha, `ficha: null`) |
  | `GET /api/portal/mis-datos` | `@SoloSesion` | 404 `sin_ficha` |
  | `GET /api/portal/familia` · `GET /api/portal/familia/{id}` | `@SoloSesion` | 404 `sin_ficha`, 404 `no_encontrado` |
  | `GET /api/portal/solicitud` (la última) | `@SoloSesion` | 404 `sin_ficha` |
  | `POST /api/portal/solicitud` | `@SoloSesion` | 409 `solicitud_pendiente`, 422 `validacion` (`sin_cambios`, formato) |
  | `DELETE /api/portal/solicitud/{id}` (anular) | `@SoloSesion` | 404, 409 `solicitud_resuelta` |
  | `GET /api/censo/solicitudes?estado=&pagina=` · `GET …/{id}` | `CENSO:VER` | 404 |
  | `POST /api/censo/solicitudes/{id}/aplicar` · `…/rechazar` `{motivo}` | `CENSO:EDITAR` | 404, 409 `solicitud_resuelta`, 409 `ya_de_baja`, 422 |
  Todas las escrituras respetan `SOLO_LECTURA` (filtro existente). Aplicar y rechazar con bloqueo
  optimista: la segunda resolución devuelve `409 solicitud_resuelta` (idempotente, un solo correo).
- **Auditoría:** `solicitud.crear`, `solicitud.anular`, `solicitud.aplicar` (campos cambiados, sin
  valores), `solicitud.rechazar`. Leer los datos propios en el portal **no** se audita (es el
  interesado); la consulta de la ficha completa desde Gestión se sigue auditando como en S15.
- **Frontend:** `features/portal`: `portal-inicio` (tarjetas), `mis-datos`, `familia` (lista y
  detalle), `solicitud-cambio` (formulario con valores actuales prellenados y solo envía lo cambiado);
  `features/gestion/censo/solicitudes` (lista y detalle, hija de la ruta de censo con su guarda).
  Estados vacío/carga/error y confirmación al anular y al rechazar.

## Pruebas obligatorias
- **Acceso por registro (el «hecho cuando»):** un hermano no ve la ficha de otro que no paga él
  (`/api/portal/familia/{id}` → 404 para un hermano de su entidad que no es dependiente, para uno de
  baja, para el propio pagador visto desde el dependiente y para un id inexistente; mismo cuerpo).
- **Acceso cruzado entre entidades:** con membresía en A y B, el portal de A no muestra datos de B; un
  usuario de A no anula ni lee solicitudes de B, ni las aplica/rechaza desde Gestión (404).
- Ningún endpoint del portal acepta un `hermanoId` del navegador; cambiar de entidad activa cambia la
  ficha devuelta.
- Sin ficha vinculada: `inicio` con `ficha: null` y `mis-datos` 404 `sin_ficha`. Sin entidad: 409.
- Respuestas: DNI e IBAN siempre enmascarados; dependientes sin DNI, teléfono, dirección ni IBAN.
- Solicitud: validaciones, `sin_cambios`, una sola pendiente (también con dos peticiones simultáneas:
  manda el único parcial), anular, aplicar vuelca solo los campos propuestos, rechazar exige motivo,
  doble resolución → 409 y un solo correo en el outbox, `SOLO_LECTURA` → 409.
- Migración (Testcontainers, PostgreSQL 18): teléfono y dirección propuestos no aparecen en claro.
- Autorización de Gestión: sin `CENSO:VER` no lista; con `VER` sin `EDITAR` no aplica ni rechaza.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- Frontend: servicio y componentes del portal y de solicitudes; menú del portal; `rutas-protegidas`;
  e2e: hermano entra → ve sus datos → pide un cambio → Secretaría lo aplica → el hermano ve el dato
  nuevo; y un hermano sin ficha ve el aviso. axe sin infracciones en las pantallas nuevas.

## Amenazas (STRIDE breve)
- **Suplantación / IDOR:** ver la ficha de otro cambiando el id → la ficha sale de la sesión y los
  dependientes se filtran por `pagador_id = yo`; 404 uniforme (sin enumeración).
- **Manipulación:** el hermano cambiando su ficha por su cuenta → solo propone; aplica Secretaría con
  `CENSO:EDITAR`. Cambiar el IBAN sin mandato → no es un campo de la solicitud.
- **Repudio:** auditoría de crear, anular, aplicar y rechazar, con quién y cuándo.
- **Revelación:** datos de dependientes reducidos; DNI e IBAN enmascarados; valores propuestos cifrados;
  nada sensible en logs ni en la auditoría.
- **Denegación de servicio:** una solicitud pendiente por hermano y comentario acotado.
- **Elevación:** el portal no usa la matriz pero sí exige membresía activa con ficha en la entidad
  activa; un hermano bloqueado o de baja no entra (S13, S16).

## Hecho cuando
- Un hermano no puede ver la ficha de otro que no paga él (prueba automática, también entre entidades).
- El hermano ve su inicio y sus datos, pide un cambio, Secretaría lo aplica o rechaza y el hermano
  recibe el aviso y ve el resultado.
- CI verde con cobertura ≥ 85 %, textos en `es.json`, documentación y backlog al día.
