# S24 · Convocatorias

**Épica:** E5 · **Depende de:** S22, S07 (y S11, S13, S15, S21) · **Estado:** pendiente

## Objetivo
Que Secretaría prepare y envíe por correo las **convocatorias** de juntas y asambleas (tipo, fecha,
lugar, orden del día y destinatarios), que aparezcan solas en el **calendario** y que el día de la
reunión registre la **asistencia** y vea si hay **quórum**. Reenviar una convocatoria nunca duplica el
correo a quien ya lo recibió.

## Leer antes
ESPECIFICACION §6 (Secretaría) · ARQUITECTURA §5 (permisos, módulos, terminología) · fichas S11
(`tipo_acto`), S21 (`AvisoAnuncio`: destinatarios por perfiles + hermanos, un correo por dirección),
S22 (`EventosService`, «con cargo», fechas locales ↔ UTC) y S07 (outbox `correo_saliente`).

## Alcance
- Incluye:
  - **Convocatoria:** **tipo de acto** obligatorio (de los actos propios de S11: Junta ordinaria,
    Junta extraordinaria, Asamblea general…), **título** (≤ 150; por defecto el nombre del tipo),
    **fecha y hora de primera convocatoria** y, opcional, **hora de segunda convocatoria** el mismo día
    (posterior a la primera), **lugar** (≤ 200, con el atajo de cuartel / casa hermandad de S22),
    **orden del día** como lista numerada de puntos (1–30 puntos, ≤ 500 caracteres cada uno, se pueden
    reordenar) y **observaciones** opcionales en texto sin formato (≤ 2.000).
  - **Destinatarios**, como el tablón: **todos los hermanos activos** o una **selección** de perfiles
    (resueltos al convocar) y hermanos concretos. Se ve el alcance antes de enviar: «N convocados,
    M correos distintos, K sin correo».
  - **Estados:** `BORRADOR` → `CONVOCADA` → `CELEBRADA`; `CANCELADA` desde `BORRADOR` o `CONVOCADA`.
    En borrador todo se edita. Al **convocar** se fija la lista de convocados (foto del censo en ese
    momento, para el quórum) y se envía el correo. Una convocatoria convocada solo permite cambiar
    lugar, horas y observaciones (y entonces se ofrece «Avisar del cambio» a todos); el orden del día
    y los destinatarios quedan fijos (si cambian, se cancela y se hace otra).
  - **Envío por correo** con el outbox: asunto «Convocatoria: {título}», fecha y horas en
    `Europe/Madrid`, lugar, orden del día y enlace al portal. Un correo por **dirección distinta**
    (como S21). Cada envío queda **registrado** por convocado: dirección, fecha y tipo
    (`CONVOCATORIA`, `CAMBIO`, `CANCELACION`).
  - **Reenviar** (el «hecho cuando»): envía **solo** a los convocados cuya dirección aún no recibió
    ese tipo de correo (p. ej. alguien que no tenía correo y ya lo tiene, o un hermano añadido a la
    lista). La pantalla dice «Se enviará a N personas que aún no la recibieron». Pulsar dos veces, o
    dos peticiones a la vez, no duplica nada (restricción única en BD).
  - **Añadir convocados** después de convocar (p. ej. un alta reciente): hermanos sueltos; reciben el
    correo con «Reenviar».
  - **Calendario:** al convocar se crea un **evento** en el calendario (tipo de acto, horas, lugar;
    visibilidad `TODOS` si se convoca a todos y `SOLO_CARGOS` si es una selección). El evento queda
    **ligado** a la convocatoria: se actualiza con ella, se cancela con ella y en Gestión del
    calendario no se puede editar ni borrar suelto (`409 gestionado_por_convocatoria`, con enlace a la
    convocatoria).
  - **Confirmación previa en el portal:** el convocado ve sus convocatorias en `/portal/convocatorias`
    (próximas y pasadas) y puede marcar «Asistiré» / «No asistiré» hasta la hora de la primera
    convocatoria. Es orientativo: Secretaría lo ve como columna.
  - **Asistencia y quórum** (Gestión, desde la hora de la reunión): lista de convocados con
    `PRESENTE` / `AUSENTE` (por defecto) / `EXCUSADO`, búsqueda y «marcar todos presentes». **Quórum**
    por convocatoria, con valores por defecto: primera convocatoria **mitad más uno** de los
    convocados, segunda **sin mínimo** (editables como porcentaje entero 0–100). La pantalla muestra
    «Presentes 23 de 40 · hay quórum en primera convocatoria» (o en segunda, o «sin quórum»). Al
    **cerrar la asistencia** la convocatoria pasa a `CELEBRADA` y la lista queda fija (se puede
    reabrir con `SECRETARIA:EDITAR` mientras no tenga acta; las actas llegan en S25).
  - **Gestión** (`/gestion/secretaria/convocatorias`): lista paginada con filtro por estado y año,
    alta/edición, vista previa del correo, convocar (con confirmación), reenviar, cancelar (con
    confirmación y aviso opcional), asistencia. Entrada de menú «Secretaría → Convocatorias».
  - Textos en `es.json`, terminología por tipo de entidad, WCAG 2.2 AA, móvil primero (la lista de
    asistencia se usa en la puerta con el móvil).
- No incluye:
  - Actas (S25), envío de documentos con enlace seguro (S26) ni adjuntos en la convocatoria.
  - Delegación de voto o representación (se puede añadir con `REPRESENTADO` más adelante).
  - Voto, censo electoral o exclusión de menores del quórum: cuentan todos los convocados.
  - PDF de la convocatoria o carta en papel para quien no tiene correo (la lista «sin correo» sirve
    para avisarles a mano).
  - Recordatorio automático antes de la reunión.

## Diseño
- **Migración** `V20__convocatorias.sql`:
  - `convocatoria` (`id`, `entidad_id`, `tipo_acto_id` → `tipo_acto` compuesta, `titulo`, `primera`
    `timestamptz`, `segunda` `timestamptz` nula (`> primera`, mismo día en Madrid lo valida el servicio),
    `lugar`, `observaciones`, `destino` `TODOS | SELECCION`, `estado`, `quorum_primera` y
    `quorum_segunda` `smallint` 0–100 nulos (nulo en primera = **mitad más uno**, `floor(n/2)+1`;
    con valor, `ceil(n·p/100)`; segunda por defecto 0 = sin mínimo), `evento_id` nulo, `convocada_en`,
    `celebrada_en`, `cancelada_en`, auditoría de autor y `version`). Índice `(entidad_id, estado, primera DESC)`.
  - `convocatoria_punto` (`convocatoria_id`, `orden`, `texto`), único `(convocatoria_id, orden)`.
  - `convocatoria_destinatario` (perfil o hermano, como `anuncio_destinatario`).
  - `convocatoria_convocado` (foto al convocar: `hermano_id` nulo, `usuario_id` nulo — uno de los dos —,
    `nombre`, `confirmacion` `SI | NO` nula, `asistencia` `PRESENTE | AUSENTE | EXCUSADO`),
    únicos `(convocatoria_id, hermano_id)` y `(convocatoria_id, usuario_id)`.
  - `convocatoria_envio` (`convocatoria_id`, `convocado_id`, `email_huella` (SHA-256 de la dirección
    normalizada, sin guardar la dirección), `tipo`, `correo_saliente_id`, `creado`) con **único
    `(convocatoria_id, email_huella, tipo)`**: es lo que impide el duplicado aunque dos peticiones
    lleguen a la vez (`INSERT … ON CONFLICT DO NOTHING` y solo se encola el correo si se insertó).
    Para `CAMBIO` el tipo lleva el número de aviso (`CAMBIO_1`, `CAMBIO_2`…) para poder avisar de
    varios cambios sin repetir el mismo.
  - `evento`: columnas `origen` (`MANUAL` por defecto | `CONVOCATORIA`) y `origen_id` nulo; el módulo
    calendario no conoce la tabla de convocatorias.
- **Backend** (paquete `secretaria`): `Convocatoria extends EntidadScoped`, `ConvocatoriasService`,
  `AvisoConvocatoria` (resuelve destinatarios con `MembresiaService` y `ContactosCensoService` como
  S21), `AsistenciaService`, `ConvocatoriasPortalService`. Usa `EventosService.crearGestionado`,
  `actualizarGestionado`, `cancelarGestionado` (nuevos, en calendario) sin tocar sus tablas. El
  tipo de acto en uso por convocatorias también da `409 en_uso` al borrarlo.
- **API:**
  | Método y ruta | Permiso | Errores |
  |---|---|---|
  | `GET /api/secretaria/convocatorias?estado=&anio=&pagina=` | `SECRETARIA:VER` | 422 |
  | `GET /api/secretaria/convocatorias/{id}` (con puntos, destinatarios, convocados y envíos) | `SECRETARIA:VER` | 404 |
  | `POST /api/secretaria/convocatorias` · `PUT …/{id}` | `SECRETARIA:EDITAR` | 404, 409 `estado_no_valido`, 422 `validacion` |
  | `POST …/{id}/alcance` (vista previa de destinatarios) | `SECRETARIA:VER` | 404 |
  | `POST …/{id}/convocar` | `SECRETARIA:EDITAR` | 404, 409 `estado_no_valido`, 422 `sin_convocados` / fecha pasada |
  | `POST …/{id}/reenviar` (devuelve cuántos se encolaron) | `SECRETARIA:EDITAR` | 404, 409 |
  | `POST …/{id}/avisar-cambio` | `SECRETARIA:EDITAR` | 404, 409 |
  | `POST …/{id}/convocados` (añadir hermanos) | `SECRETARIA:EDITAR` | 404, 409, 422 (hermano de otra entidad o de baja) |
  | `POST …/{id}/cancelar` (`{avisar: bool}`) | `SECRETARIA:EDITAR` | 404, 409 |
  | `PUT …/{id}/asistencia` (lote de `{convocadoId, asistencia}`) · `PUT …/{id}/quorum` | `SECRETARIA:EDITAR` | 404, 409 (antes de la hora o cerrada), 422 |
  | `POST …/{id}/cerrar-asistencia` · `POST …/{id}/reabrir-asistencia` | `SECRETARIA:EDITAR` | 404, 409 |
  | `DELETE …/{id}` (solo borrador) | `SECRETARIA:EDITAR` | 404, 409 |
  | `GET /api/portal/convocatorias` · `GET /api/portal/convocatorias/{id}` | `@SoloSesion` | 409 `sin_entidad_activa`, 404 |
  | `PUT /api/portal/convocatorias/{id}/confirmacion` (`SI`/`NO`) | `@SoloSesion` | 404, 409 (pasada la hora o cancelada) |
  | `PUT/DELETE /api/calendario/eventos/{id}` (cambia) | como en S22 | + 409 `gestionado_por_convocatoria` |
  Escrituras respetan `SOLO_LECTURA`. En el portal solo veo las convocatorias en las que estoy
  convocado (por mi ficha o mi usuario); el resto, de mi entidad o de otra, da el **mismo 404**.
- **Auditoría:** `convocatoria.crear`, `.editar`, `.convocar` (n.º de correos), `.reenviar`,
  `.avisar_cambio`, `.cancelar`, `.asistencia` (resumen, sin lista), `.cerrar`, `.reabrir`, `.borrar`.
  Sin direcciones de correo en logs ni en la auditoría.
- **Frontend:** `features/gestion/secretaria/convocatorias` (lista, formulario con orden del día
  reordenable por botones subir/bajar —no solo arrastrar—, selector de destinatarios reutilizado del
  tablón, detalle con envíos y acciones, pantalla de asistencia móvil), `features/portal/convocatorias`
  (lista, detalle, confirmar), tarjeta «Próximas convocatorias» en el inicio del portal solo si hay
  alguna. Plantilla de correo `convocatoria` (y `convocatoria-cambio`, `convocatoria-cancelada`).

## Pruebas obligatorias
- **El «hecho cuando»:** convocar → un correo por dirección; reenviar sin cambios → 0 correos;
  añadir un correo a un hermano sin él o añadir un convocado → reenviar envía solo a ese; dos
  `reenviar` concurrentes → sin duplicados (prueba con hilos sobre PostgreSQL real). Dos convocados
  con la misma dirección (pagador y dependiente) → un solo correo.
- **Acceso cruzado entre entidades:** un usuario de A no lee, edita, convoca, reenvía ni marca
  asistencia en convocatorias de B (404); no usa tipos de acto, perfiles ni hermanos de B (422); el
  portal de A no muestra convocatorias de B; el evento creado es de la entidad de la convocatoria.
- Portal: un hermano no convocado no la ve (404, ni en la lista); confirmar tras la hora → 409.
- Estados y validaciones: transiciones no válidas → 409; editar orden del día tras convocar → 409;
  segunda ≤ primera u otro día → 422; 0 o 31 puntos → 422; convocar en el pasado → 422; `SOLO_LECTURA`.
- Quórum: mitad más uno con 40 y 41 convocados, porcentajes, segunda sin mínimo, sin segunda hora.
- Calendario: convocar crea el evento con la visibilidad correcta; editar horas lo actualiza;
  cancelar lo cancela; editar o borrar el evento desde el calendario → 409; borrar un acto con
  convocatorias → 409 `en_uso`.
- Autorización: con `SECRETARIA:VER` sin `EDITAR` no escribe; sin `VER` no lista.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- Migración (Testcontainers, PostgreSQL 18).
- Frontend: servicios, formulario (puntos, reordenar, validaciones), asistencia (contador y
  quórum), portal; `rutas-protegidas`; e2e: Secretaría crea y convoca una junta → aparece en el
  calendario → reenviar dice 0 → el hermano la ve y confirma → asistencia y quórum en 360 px. axe
  sin infracciones.

## Amenazas (STRIDE breve)
- **Revelación / IDOR:** ver convocatorias ajenas cambiando el id → filtro por entidad y por
  convocado en el portal; 404 uniforme. El registro de envíos guarda la huella del correo, no la
  dirección.
- **Manipulación:** textos guardados y pintados como texto (sin HTML), también en el correo; tipo de
  acto, perfiles y hermanos validados contra la entidad activa; el evento ligado no se toca desde el
  calendario.
- **Repudio:** auditoría de convocar, reenviar, cancelar y cierre de asistencia.
- **Denegación de servicio / abuso de correo:** el reenvío no duplica (restricción única); límite de
  10 envíos por minuto y entidad en convocar/reenviar/avisar (429); el outbox ya reparte el envío.
- **Elevación:** escribir exige `SECRETARIA:EDITAR`; el portal nunca acepta entidad, ficha ni perfiles
  del navegador.

## Hecho cuando
- Reenviar una convocatoria no duplica el correo a quien ya la recibió (prueba automática, también
  con peticiones concurrentes).
- La convocatoria aparece en el calendario, el convocado la ve y confirma en el portal y Secretaría
  registra la asistencia con el quórum calculado, también en móvil (360 px).
- CI verde con cobertura ≥ 85 %, textos en `es.json`, documentación y backlog al día.
