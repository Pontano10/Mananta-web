# S49 · Cobro por asistencia a actos

**Épica:** E6 · **Depende de:** S24 (convocatorias y asistencia), S28 (cuotas extraordinarias), S50 · **Estado:** hecho

## Objetivo
Que Tesorería cobre un acto con precio por asistente (por ejemplo, una comida de convivencia) emitiendo **un recibo
a cada hermano que asistió**, sacado de la lista de asistencia de la convocatoria, sin teclear la lista otra vez. Es
la forma de cobrar a los hermanos a prueba solo lo que consumen (petición del responsable, 2026-12-21).

## Leer antes
Backlog S49 · ficha S24 (convocados, `confirmacion`, `asistencia`, cierre = `CELEBRADA`) · ficha S28 (cuota
extraordinaria, emitir, añadir, quitar, retirar, idempotencia) · ficha S50 (frecuencia y duración máxima de plazos)
· ESPECIFICACION §6 y §7.

## Decisiones (confirmadas por el responsable el 2026-12-23)
1. **Quién paga:** los convocados marcados **PRESENTE** en la lista de asistencia **cerrada** (convocatoria
   `CELEBRADA`). Quien confirmó «Asistiré» y no vino no paga.
2. **Quién pone el precio:** quien tenga **TESORERIA:EDITAR**, al crear el cobro. Presidencia puede hacerlo si se le
   da ese permiso en la matriz (S12).
3. **A quién se aplica:** por defecto a todos los presentes con ficha; en cada cobro se pueden marcar **solo algunas
   categorías** (por ejemplo, «a prueba») y quitar hermanos sueltos.

## Alcance
- Incluye:
  - **Nueva selección `ASISTENTES`** en las cuotas extraordinarias (S28), junto a Todos / Por categorías / Hermanos
    concretos: «Asistentes a una convocatoria». Se elige una convocatoria **celebrada** de la entidad y,
    opcionalmente, categorías que la filtran (vacío = todas).
  - **Hermanos del cobro al emitir:** convocados `PRESENTE` **con ficha** (`hermano_id`), en estado `ACTIVO` y, si
    hay categorías marcadas, de esas categorías. Los convocados sin ficha (solo acceso) y los de baja no entran; la
    vista previa dice cuántos quedan fuera y por qué.
  - Todo lo demás es S28/S50 sin cambios: importe único por hermano, fecha de cargo, plazos y frecuencia, pagador,
    forma de pago, numeración correlativa, idempotencia, quitar a un hermano, añadir hermanos y retirar la emisión.
  - **Asistencia corregida después:** si Secretaría reabre la lista y añade presentes, el detalle de la cuota avisa
    de «N presentes sin recibo» y ofrece **«Añadir los que faltan»** (solo añade; quitar sigue siendo manual por
    fila, porque puede haber cobros). Emitir exige la convocatoria celebrada (`409 asistencia_abierta`).
  - **Convocatorias elegibles:** lista de convocatorias celebradas (título, fecha, presentes con ficha) servida por
    Tesorería, para que Tesorería no necesite permiso de Secretaría.
  - **Atajo desde la convocatoria:** en el detalle de una convocatoria celebrada, quien tenga TESORERIA:EDITAR ve
    «Cobrar asistencia», que abre el formulario de cuota extraordinaria con la convocatoria elegida y el concepto
    propuesto («Asistencia: <título>»).
  - **Quién pagó en mano** (pedido por el responsable el 2026-12-23: cómo paga cada uno no se sabe hasta el acto):
    en la cuota emitida, Tesorería marca a los que pagaron en efectivo o por transferencia y apunta el cobro de una
    vez (todos los plazos pendientes de esa cuota, aunque tengan pagadores distintos; los ya cobrados se saltan). Esos
    recibos ya no entran en la remesa; los demás se domicilian si hay mandato o quedan para ventanilla.
  - Varias cuotas por convocatoria se permiten (por ejemplo, comida y autobús); el formulario avisa si ya hay otra.
  - Auditoría: la de S28, con `convocatoria` en los detalles de `cuota_extra.crear`/`emitir`/`anadir`.
- No incluye:
  - Precio distinto por categoría o por hermano (una cuota = un importe; otro importe, otra cuota).
  - Cobro de eventos del calendario sin convocatoria (no tienen lista de asistencia); se usa una convocatoria del
    tipo de acto correspondiente (por ejemplo, «Convivencia»).
  - Inscripción con pago en línea, aforo o lista de espera.
  - Aviso por correo al emitir (los recibos ya se ven en «Mis recibos», S32).

## Diseño

### Migración `V42__cobro_por_asistencia.sql`
- `cuota_extraordinaria`: columna `convocatoria_id UUID NULL` con FK compuesta `(entidad_id, convocatoria_id)` →
  `convocatoria (entidad_id, id)` (sin cascada: no se borra una convocatoria con cobros; las celebradas ya no se
  borran). `ck_cuota_extra_alcance` admite `'ASISTENTES'`; nuevo CHECK `(alcance = 'ASISTENTES') = (convocatoria_id
  IS NOT NULL)`; `ck_cuota_extra_ingreso` sigue igual. Índice `(entidad_id, convocatoria_id) WHERE convocatoria_id
  IS NOT NULL`.
- Las categorías del filtro reutilizan `cuota_extraordinaria_categoria`.
- Sin editar migraciones anteriores.

### Backend
- `secretaria`: `AsistenciaService.presentesParaCobro(convocatoriaId)` → `api.PresentesConvocatoria(id, titulo,
  fecha, celebrada, hermanoIds, presentesSinFicha)`; `404` si no es de la entidad. `ConvocatoriasService
  .celebradas(pagina)` → resumen paginado. Tesorería solo usa esos servicios (regla ArchUnit).
- `tesoreria`: `CuotasExtraordinariasService` resuelve la selección `ASISTENTES` con el servicio de secretaría y el
  de censo (`hermanosParaCuota`), y añade `anadirFaltantes`.

| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /api/tesoreria/extraordinarias/convocatorias?pagina=` (celebradas) | TESORERIA:EDITAR | 400 |
| `POST`/`PUT /api/tesoreria/extraordinarias` con `alcance=ASISTENTES`, `convocatoriaId`, `categorias` | TESORERIA:EDITAR | 400, 422 `convocatoria_no_encontrada`, `categoria_no_encontrada` |
| `GET /api/tesoreria/extraordinarias/{id}/vista-previa` (gana `fueraSinFicha`, `fueraBaja`, `fueraCategoria`) | TESORERIA:EDITAR | 404 |
| `POST /api/tesoreria/extraordinarias/{id}/emision` | TESORERIA:EDITAR | 404, 409 `asistencia_abierta`, 422 `seleccion_vacia` |
| `POST /api/tesoreria/extraordinarias/{id}/asistentes` (añadir los que faltan) | TESORERIA:EDITAR | 404, 409 `conflicto`, `asistencia_abierta` |
| `POST /api/tesoreria/extraordinarias/{id}/cobros` `{hermanos, fecha, medio, nota}` (quién pagó en mano) | TESORERIA:EDITAR | 404, 422 `hermano_no_encontrado`, 409 `recibo_en_remesa` |

- Convocatoria de otra entidad, cancelada o inexistente → `422 convocatoria_no_encontrada` (mismo error, sin
  enumeración).

### Frontend
- Formulario de cuota extraordinaria: cuarta opción «Asistentes a una convocatoria» con selector de convocatorias
  celebradas y casillas de categorías (opcional); resumen «Se emitirán 23 recibos por 460,00 € · 2 presentes sin
  ficha y 1 de baja quedan fuera». Admite `?convocatoria=<id>` para el atajo.
- Detalle de la cuota: enlace a la convocatoria (si se tiene permiso), aviso «N presentes sin recibo» y botón
  «Añadir los que faltan» con confirmación.
- Detalle de convocatoria celebrada: botón «Cobrar asistencia» si el usuario tiene TESORERIA:EDITAR.
- Textos en `es.json`; códigos nuevos en `CODIGOS_CONOCIDOS`.

## Pruebas obligatorias
- **Selección:** solo presentes (ni ausentes ni excusados ni «Asistiré» sin presencia); sin ficha y bajas fuera;
  filtro de categorías; vista previa con los motivos; `seleccion_vacia`.
- **Estados:** emitir con la asistencia abierta o reabierta → `409 asistencia_abierta`; convocatoria cancelada →
  422.
- **Añadir los que faltan:** tras reabrir, marcar un presente más y cerrar, solo emite el suyo; repetir no duplica.
- **Idempotencia** heredada de S28 (emitir dos veces y en paralelo).
- **Autorización:** TESORERIA:VER no crea ni emite; SECRETARIA:EDITAR sin Tesorería no puede; NINGUNO → 403.
- **Acceso cruzado:** convocatoria de B en una cuota de A → 422; cuotas de B → 404; la lista de convocatorias
  celebradas solo trae las de la entidad.
- **Migración** con Testcontainers: CHECK alcance/convocatoria y FK compuesta.
- **Arquitectura:** tesorería no usa repositorios ni entidades de secretaría; sin ciclos.
- Frontend: servicio y formulario (opción nueva, resumen, parámetro de la URL); e2e convocatoria celebrada →
  «Cobrar asistencia» → emitir → recibos; axe sin fallos.

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** permisos de Tesorería; entidad de la sesión; Secretaría no puede emitir recibos.
- **Manipulación:** la lista de pagadores sale del servidor (presentes de la convocatoria), nunca del navegador;
  importe validado en servidor.
- **Repudio:** auditoría con convocatoria, número de recibos y total.
- **Divulgación:** la lista de convocatorias para Tesorería solo da título, fecha y recuentos; IDs de otra entidad
  dan 404/422 iguales.
- **Denegación de servicio:** límites de S28 (≤ 5.000 hermanos, lotes, bloqueo por entidad).
- **Integridad entre entidades:** FK compuesta `(entidad_id, convocatoria_id)`.

## Hecho cuando
- Desde una convocatoria celebrada se emite un recibo por hermano presente (filtrable por categorías) con la
  numeración, pagador y forma de pago de S28, y aparece en recibos, remesas y «Mis recibos» sin más cambios.
- Corregir la asistencia y «Añadir los que faltan» no duplica.
- Permisos y acceso cruzado probados; CI verde.
