# S37 · Solicitud y aprobación de reservas

**Épica:** E8 (la cierra) · **Depende de:** S36 (espacios y franjas), S29 (recibos y anulación), S22/S24
(calendario y eventos gestionados), S20 (portal y ficha de la sesión) · **Estado:** hecho

## Objetivo
Que un hermano **pida** desde su portal un espacio en una fecha y franja, que quien gestiona Reservas la
**apruebe o rechace** con aviso por correo, que se emita un **recibo** si tiene coste y que la reserva
aprobada salga en el calendario como **«ocupado»**, sin decir quién reserva. Dos reservas aprobadas del mismo
espacio **nunca se solapan**, tampoco con peticiones simultáneas.

## Leer antes
ESPECIFICACION §9 · S36 (espacios, franjas, antelaciones, costes) · S29 (`anular` de recibos) · S24
(`EventosService.crearGestionado`) · S20 (`MembresiaService.hermanoDeLaSesion`) · S31 (recibo de tipo propio).

## Decisión del responsable (2026-12-20)
- **Secretaría pasa a `EDITAR` en Reservas** (valor inicial y, por migración, en las entidades cuyo perfil
  Secretaría nunca se cambió en la matriz). Así aprueba Secretaría, como dice la especificación.

## Alcance
- Incluye:
  - **Portal** (`/portal/reservas`, solo con el módulo activo): espacios no archivados con su descripción,
    aforo, normas y franjas (días, horario y coste); **ocupación** de un espacio por días (solo tramos
    ocupados, sin nombres); **solicitud** con fecha, franja, en `HORAS` hora de inicio y número de horas,
    uso o motivo (≤300, obligatorio), número de personas (opcional, ≤ aforo) y aceptación de las normas
    (obligatoria si el espacio tiene normas); **mis reservas** con su estado e importe; **cancelar** una
    solicitud pendiente.
  - **Reglas al pedir:** ficha vinculada a la sesión y de alta (`ACTIVO`); espacio no archivado; la franja
    se ofrece ese día de la semana; fecha entre hoy + antelación mínima y hoy + antelación máxima (en
    `Europe/Madrid`); en `HORAS`, inicio en tramos de 15 minutos dentro de la ventana, horas enteras entre la
    duración mínima y máxima y fin dentro de la ventana; **no choca con una aprobada** (409 `ocupado`); como
    mucho **5 pendientes por hermano** (409 `limite_alcanzado`).
  - **Importe:** se calcula en el servidor al pedir (coste de la franja o coste por hora × horas) y queda
    fijado en la reserva, igual que su fecha, horario y nombre de franja (cambiar la franja no altera
    reservas ya pedidas).
  - **Gestión** (`/gestion/reservas`, pestaña «Solicitudes»): lista por estado (pendientes primero, por
    fecha), aviso de cuántas pendientes hay, detalle con hermano, espacio, fecha, franja, importe, uso y
    personas, y marca **«choca con una aprobada»**. Acciones:
    - **Aprobar** (con `version`): vuelve a comprobar el solape bajo bloqueo; emite el recibo si hay importe
      (salvo que se marque «sin coste»); crea el evento «ocupado» en el calendario; avisa por correo.
    - **Rechazar** con motivo obligatorio (≤300), que se envía al hermano.
    - **Cancelar** una aprobada con motivo: retira el evento del calendario, anula el recibo si no tiene
      cobros ni está en una remesa (si no, lo deja y lo avisa para que Tesorería lo revise) y avisa por correo.
  - **Recibo** de tipo `RESERVA`: hermano = quien pide, pagador = su pagador (o él), domiciliación si quien
    paga tiene mandato vigente y si no ventanilla, fecha de cargo = día de aprobación, concepto «Reserva de
    {espacio}, {fecha} ({franja})». Sus cobros van a la categoría de sistema **«Reservas de espacios»**
    (PGC 752) del libro.
  - **Calendario:** evento gestionado (origen `RESERVA`) «{espacio}: ocupado», visible para todos, sin
    descripción ni datos de quien reserva; no se edita desde el calendario (409).
  - Con reservas, un espacio o una franja ya **no se borran** (409 `en_uso`): se archivan.
  - Auditoría de solicitudes, aprobaciones, rechazos y cancelaciones (sin datos personales en el detalle).
- No incluye:
  - Que la gestión registre una reserva en nombre de un hermano, fianzas, descuentos, fechas bloqueadas,
    lista de espera o reservas periódicas (si hacen falta, más adelante).
  - Que el hermano cancele una reserva ya aprobada (lo pide a la entidad, que la cancela).

## Diseño

### Migración `V32__reservas.sql`
- `CREATE EXTENSION IF NOT EXISTS btree_gist` (extensión de confianza de PostgreSQL).
- `reserva` (`id`, `entidad_id`, `espacio_id`, `franja_id`, `hermano_id`, `solicitado_por`, `fecha`,
  `franja_nombre`, `tipo_franja`, `hora_inicio`, `hora_fin`, `inicio`, `fin` (`timestamptz`), `importe`,
  `uso`, `personas`, `estado` PENDIENTE/APROBADA/RECHAZADA/CANCELADA, `motivo`, `sin_coste`, `resuelta`,
  `resuelta_por`, `recibo_id`, `evento_id`, `version`, `creado`), FK compuestas por entidad (espacio,
  franja y hermano sin borrado en cascada) e índices por entidad/estado y por hermano.
- **Restricción de exclusión**: `EXCLUDE USING gist (entidad_id WITH =, espacio_id WITH =,
  tstzrange(inicio, fin) WITH &&) WHERE (estado = 'APROBADA')`. Es la red de seguridad: aunque dos
  aprobaciones lleguen a la vez, la base de datos no deja guardar la segunda.
- `recibo.tipo` admite `RESERVA`; `categoria_movimiento.sistema` admite `RESERVAS`; `evento.origen` admite
  `RESERVA`.
- Secretaría `VER` → `EDITAR` en Reservas en los perfiles base que no se han cambiado nunca en la matriz
  (sin auditoría `permisos.cambiar`).

### API
| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /api/reservas/portal/espacios` | sesión con ficha | 404 `sin_ficha` |
| `GET /api/reservas/portal/espacios/{id}/ocupacion?desde&hasta` (≤ 62 días) | sesión con ficha | 404, 422 |
| `GET /api/reservas/portal/mias` | sesión con ficha | 404 `sin_ficha` |
| `POST /api/reservas/portal` | sesión con ficha | 404, 409 `ocupado`/`limite_alcanzado`, 422 |
| `POST /api/reservas/portal/{id}/cancelar` | sesión con ficha (solo las suyas) | 404, 409 `solicitud_resuelta` |
| `GET /api/reservas/solicitudes?estado=&pagina=` | `RESERVAS:VER` | — |
| `GET /api/reservas/solicitudes/pendientes` | `RESERVAS:VER` | — |
| `GET /api/reservas/solicitudes/{id}` | `RESERVAS:VER` | 404 |
| `POST /api/reservas/solicitudes/{id}/aprobar` | `RESERVAS:EDITAR` | 404, 409 `ocupado`/`conflicto`/`solicitud_resuelta` |
| `POST /api/reservas/solicitudes/{id}/rechazar` | `RESERVAS:EDITAR` | 404, 409, 422 |
| `POST /api/reservas/solicitudes/{id}/cancelar` | `RESERVAS:EDITAR` | 404, 409, 422 |

El portal va bajo `/api/reservas/**` para que el módulo apagado dé 404 también allí. La ficha sale siempre de
la sesión; una reserva de otro hermano o de otra entidad da el mismo 404 que una inexistente.

### Concurrencia
Pedir y aprobar toman un bloqueo de transacción por espacio (`pg_advisory_xact_lock`), comprueban solapes con
las aprobadas y, además, la restricción de exclusión traduce cualquier choque restante a 409 `ocupado`. Las
acciones de gestión llevan `version` (409 `conflicto`) y una resuelta no se resuelve dos veces
(409 `solicitud_resuelta`), así que solo sale un correo.

### Frontend
- Portal: entrada «Reservas» en el menú si el módulo está activo; lista «Mis reservas» y formulario de
  solicitud (espacio → normas y franjas → fecha → franja → horas), con la ocupación del día elegido y el
  importe calculado antes de enviar.
- Gestión: pestañas «Espacios» y «Solicitudes» en `/gestion/reservas`; detalle con aprobar (con «sin coste»),
  rechazar y cancelar con confirmación y motivo. Sin `RESERVAS:EDITAR`, solo lectura.
- Textos en `es.json`.

## Pruebas obligatorias
- **Solapes:** dos solicitudes del mismo tramo pueden estar pendientes, pero solo una se aprueba; la segunda
  da 409 `ocupado`, también con **aprobaciones simultáneas** (hilos) y aunque se salte el servicio
  (restricción de exclusión). Tramos contiguos sí caben; día completo choca con medio día.
- **Reglas al pedir:** antelación mínima y máxima, día de la semana, ventana y duración en `HORAS`, espacio
  archivado, aforo, normas sin aceptar, límite de 5 pendientes, hermano de baja, sin ficha.
- **Aprobar:** recibo `RESERVA` con importe, pagador y forma de pago correctos; «sin coste» no emite recibo;
  evento «ocupado» sin datos del hermano; correo encolado. **Rechazar** y **cancelar** con correo; cancelar
  anula el recibo pendiente y retira el evento.
- **Autorización:** sin permiso 403, con `VER` solo lee, con `EDITAR` resuelve; Secretaría inicial con
  `EDITAR`; `PermisosPorEndpointIT` cubre los endpoints nuevos. Módulo apagado: 404 también en el portal.
- **Acceso cruzado:** B no ve ni resuelve reservas de A; un hermano no ve ni cancela las de otro; un espacio
  de A no se puede pedir desde B.
- **Migración** con Testcontainers y borrado de espacio/franja con reservas (409 `en_uso`).
- **Frontend:** servicios, formulario del portal (importe, validaciones) y solicitudes de gestión.

## Amenazas (STRIDE breve)
- **Acceso cruzado / IDOR:** filtro por `entidad_id` y por la ficha de la sesión; FK compuestas; mismo 404.
- **Suplantación:** el hermano nunca viene del navegador; sale de la membresía de la sesión.
- **Manipulación:** el importe se calcula en el servidor; `version` en gestión; exclusión en la BD.
- **Revelación:** el calendario y la ocupación no dicen quién reserva; el correo solo a quien pidió.
- **Denegación de servicio:** 5 pendientes por hermano; rango de ocupación ≤ 62 días.
- **Repudio:** auditoría de cada paso.

## Decisiones por defecto (a confirmar)
1. Las pendientes pueden solaparse entre sí; solo las aprobadas se excluyen. La gestión ve la marca
   «choca con una aprobada» y rechaza.
2. El hermano solo cancela pendientes; una aprobada la cancela la entidad.
3. Recibo con fecha de cargo el día de la aprobación; «sin coste» al aprobar para no cobrar.
4. Cancelar una aprobada con recibo cobrado o en remesa no lo anula: se avisa para que lo revise Tesorería.
5. Máximo 5 solicitudes pendientes por hermano.

## Hecho cuando
- Un hermano pide «Cuartel», «Mañana» de un sábado; Secretaría la aprueba; se emite un recibo de 20 € y el
  calendario muestra «Cuartel: ocupado» esa mañana; otra solicitud de esa mañana no se puede aprobar.
- Dos aprobaciones simultáneas del mismo tramo: una gana y la otra recibe 409 `ocupado`.
