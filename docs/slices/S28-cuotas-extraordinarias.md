# S28 · Cuotas extraordinarias

**Épica:** E6 · **Depende de:** S27 (y S17, S19) · **Estado:** pendiente

## Objetivo
Que Tesorería cree una **cuota extraordinaria** (por ejemplo, «Túnicas nuevas 2027» o «Salida
procesional 2027») con concepto, importe y fecha de cargo, la asigne a **todos los hermanos, a unas
categorías o a hermanos concretos** y emita **un recibo por hermano** en la misma tabla que los
ordinarios, de forma que cobros (S29), remesas (S30) y el portal (S32) los traten igual.

## Leer antes
ESPECIFICACION §7 (cuotas extraordinarias, pagador) · PREGUNTAS §22 («a una selección, que puede ser
todos») · ficha S27 (tabla `recibo`, contador, pagador, forma de pago, bloqueo por entidad) · S17
(categorías, pagador, mandato) · S21 (buscador de hermanos para la selección).

## Alcance
- Incluye:
  - **Cuotas extraordinarias** (`/gestion/tesoreria/extraordinarias`): lista con concepto, importe,
    fecha de cargo, hermanos, total emitido y estado (`BORRADOR`, `EMITIDA`).
  - **Datos:** concepto (≤ 150, obligatorio; va en el recibo), descripción interna opcional (≤ 1.000),
    importe por hermano (0,01–9.999,99 €), **fecha de cargo** (fecha prevista de cobro, que S30 usará
    en la remesa) y **plazos** (ver decisión pendiente: recomendación 1 por defecto, hasta 12 mensuales
    con el reparto de céntimos de S27: el sobrante va al último).
  - **Selección** (decisión PREGUNTAS §22):
    - `TODOS`: hermanos `ACTIVO` en el momento de emitir.
    - `CATEGORIAS`: los activos de las categorías marcadas.
    - `HERMANOS`: elegidos con el buscador de hermanos activos (como el tablón).
    - Antes de emitir, la pantalla muestra cuántos hermanos y qué total saldrán.
  - **Emitir** (confirmación): crea un recibo por hermano y plazo, con su **pagador** (S17) y la
    **forma de pago prevista** (`DOMICILIACION` si el pagador tiene mandato activo; si no,
    `VENTANILLA`). Numeración en el **mismo correlativo** que los ordinarios del ejercicio
    (`2027/000245`). Concepto: «Túnicas nuevas 2027» o «Túnicas nuevas 2027, plazo 2 de 3».
    Ejercicio de cada recibo = el de su fecha de cargo (actual ± 1, si no `400 periodo_no_valido`).
  - **Idempotente:** clave única `(entidad, cuota_extraordinaria, hermano, plazo)`; emitir dos veces o
    dos personas a la vez no duplica (mismo bloqueo por entidad que S27).
  - **Añadir hermanos** a una cuota ya emitida (por ejemplo, quien se apunta tarde a la salida): se
    emiten solo sus recibos. Añadir a quien ya la tiene no hace nada.
  - **Quitar a un hermano** de una cuota emitida (confirmación): borra sus recibos **mientras sigan
    pendientes** (`409 recibos_con_movimientos` cuando existan cobros o remesas en S29/S30).
  - **Retirar la emisión** (confirmación): borra todos sus recibos y la cuota vuelve a `BORRADOR`,
    con la misma condición. Un borrador se puede editar y borrar; una emitida solo cambia su
    descripción interna (el resto ya está en los recibos).
  - **Recibos:** el listado de S27 gana el filtro **tipo** (todos, ordinarios, extraordinarios) y
    **cuota extraordinaria**; la ficha del hermano («Cuota y recibos») muestra también los
    extraordinarios.
  - **Deshacer la última generación** de S27 sigue afectando solo a los ordinarios.
  - Auditoría: `cuota_extra.crear`, `cuota_extra.editar`, `cuota_extra.borrar`, `cuota_extra.emitir`,
    `cuota_extra.anadir`, `cuota_extra.quitar`, `cuota_extra.retirar` (con número de recibos y total).
- No incluye:
  - Importe distinto por categoría o por hermano (una cuota = un importe; si hace falta otro importe,
    otra cuota).
  - Inscripción del hermano desde el portal ni pago en línea (fase posterior); verlos en el portal es
    S32.
  - Aviso por correo al emitir (se valorará con S32).
  - Cobros, anulación con motivo, PDF y morosidad (S29); remesa SEPA (S30).

## Diseño

### Migración `V24__cuotas_extraordinarias.sql`
- `cuota_extraordinaria (id, entidad_id, concepto VARCHAR(150), descripcion VARCHAR(1000), importe
  NUMERIC(12,2) CHECK 0.01–9999.99, fecha_cargo DATE, plazos INTEGER CHECK 1–12, alcance VARCHAR(12)
  ('TODOS','CATEGORIAS','HERMANOS'), estado VARCHAR(10) ('BORRADOR','EMITIDA'), creado, creado_por,
  emitida, emitida_por, version)`; `UNIQUE (entidad_id, id)`; índice `(entidad_id, fecha_cargo DESC)`.
- `cuota_extraordinaria_categoria (entidad_id, cuota_extraordinaria_id, categoria_cuota_id)` y
  `cuota_extraordinaria_hermano (entidad_id, cuota_extraordinaria_id, hermano_id)`, con FK compuestas
  `(entidad_id, id)` y `ON DELETE CASCADE` desde la cuota.
- `recibo`: `tipo` admite `'EXTRAORDINARIA'`; nueva columna `cuota_extraordinaria_id` con FK compuesta;
  `generacion_id`, `categoria_cuota_id` y `fraccionamiento` pasan a admitir `NULL` con un CHECK por
  tipo (ordinaria → obligatorios; extraordinaria → `cuota_extraordinaria_id` obligatorio y los otros
  nulos). Para los extraordinarios `fecha_inicio = fecha_fin =` fecha de cargo del plazo y
  `mes_inicio` = su mes dentro del ejercicio. Índice único parcial `(entidad_id,
  cuota_extraordinaria_id, hermano_id, plazo) WHERE tipo = 'EXTRAORDINARIA'`.
- Sin editar `V23`.

### Backend (paquete `tesoreria`)
- `CuotasExtraordinariasService` (CRUD, emitir, añadir, quitar, retirar). Reutiliza de S27 el bloqueo
  por entidad, el contador de números (extraído a un `NumeradorRecibos` común) y el reparto en plazos
  de `CalendarioCuotas`. El censo se lee **solo** por `CuotasCensoService.hermanosParaCuota()`.
- API (entidad siempre de la sesión):

| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /api/tesoreria/extraordinarias?pagina=` | TESORERIA:VER | 400 |
| `GET /api/tesoreria/extraordinarias/{id}` (datos, selección, recibos) | TESORERIA:VER | 404 |
| `POST /api/tesoreria/extraordinarias` | TESORERIA:EDITAR | 400, 422 `categoria_no_encontrada`, `hermano_no_encontrado` |
| `PUT /api/tesoreria/extraordinarias/{id}` | TESORERIA:EDITAR | 400, 404, 409 `cuota_emitida`, 409 conflicto de versión |
| `DELETE /api/tesoreria/extraordinarias/{id}` (solo borrador) | TESORERIA:EDITAR | 404, 409 `cuota_emitida` |
| `GET /api/tesoreria/extraordinarias/{id}/vista-previa` | TESORERIA:EDITAR | 404 |
| `POST /api/tesoreria/extraordinarias/{id}/emision` | TESORERIA:EDITAR | 404, 400 `periodo_no_valido`, 422 `seleccion_vacia` |
| `DELETE /api/tesoreria/extraordinarias/{id}/emision` (retirar) | TESORERIA:EDITAR | 404, 409 `recibos_con_movimientos` |
| `POST /api/tesoreria/extraordinarias/{id}/hermanos` `{hermanos:[…]}` | TESORERIA:EDITAR | 404, 422 `hermano_no_encontrado` |
| `DELETE /api/tesoreria/extraordinarias/{id}/hermanos/{hermanoId}` | TESORERIA:EDITAR | 404, 409 `recibos_con_movimientos` |
| `GET /api/tesoreria/recibos?…&tipo=&extraordinaria=` | TESORERIA:VER | 400 |

- Hermanos de otra entidad o de baja en la selección → `422 hermano_no_encontrado` (mismo error para
  ambos, sin enumeración).

### Frontend
- Menú «Tesorería» → nueva entrada «Extraordinarias» (hija de la ruta con guarda, como «Cuotas»).
- **Lista:** tarjetas/tabla con estado, total y botón «Nueva cuota extraordinaria»; estado vacío
  («Aún no hay cuotas extraordinarias»).
- **Formulario:** concepto, importe (`inputmode="decimal"`, formato español), fecha de cargo, plazos,
  selección (radios Todos / Por categorías / Hermanos concretos con buscador y chips) y resumen
  «Se emitirán 84 recibos por 2.520,00 €».
- **Detalle emitida:** recibos de la cuota (número, hermano, pagador, importe, forma de pago),
  «Añadir hermanos», «Quitar» por fila y «Retirar emisión», todo con confirmación.
- Recibos: filtros «Tipo» y «Cuota extraordinaria» en la URL. Ficha del hermano: sus extraordinarios.
- Textos en `es.json`; códigos nuevos en `CODIGOS_CONOCIDOS` de `error-api.ts`.

## Pruebas obligatorias
- **Idempotencia:** emitir dos veces y en paralelo crea exactamente N × plazos recibos; añadir a quien
  ya está no duplica.
- **Selección:** todos (bajas excluidas), por categorías, hermanos concretos; pagador y forma de pago
  correctos; `seleccion_vacia`.
- **Plazos:** la suma de plazos = importe; ejercicio y número de cada plazo por su fecha.
- **Numeración:** comparte correlativo con los ordinarios sin huecos al emitir.
- **Convivencia con S27:** deshacer la última generación ordinaria no toca extraordinarios; generar
  ordinarios no se ve afectado por la unicidad nueva.
- **Estados:** editar o borrar una emitida → 409; retirar vuelve a borrador; quitar borra solo los de
  ese hermano.
- **Autorización:** VER lista y consulta pero no crea ni emite; NINGUNO → 403; matriz automática S14.
- **Acceso cruzado:** usuario de A no ve, edita, emite ni retira cuotas de B (404); categorías o
  hermanos de B en la selección → 422.
- **Migración** con Testcontainers: CHECK por tipo, unicidad parcial, FK compuestas; los recibos de
  S27 siguen válidos.
- Frontend: servicio y componentes con lógica (resumen, selección, confirmaciones); e2e crear → emitir
  → ver en recibos; axe sin fallos.

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** permisos de Tesorería declarados; entidad de la sesión.
- **Manipulación:** importe, fecha y plazos validados en servidor; una cuota emitida no cambia de
  importe (para otro importe, retirar y volver a emitir).
- **Repudio:** auditoría de crear, emitir, añadir, quitar y retirar con totales.
- **Divulgación:** sin IBAN ni DNI en las respuestas; IDs de otra entidad dan 404/422 iguales.
- **Denegación de servicio:** selección ≤ 5.000 hermanos; inserción por lotes; bloqueo por entidad.
- **Integridad entre entidades:** FK compuestas `(entidad_id, id)` en cuota, categoría, hermano y
  pagador.

## Decisiones pendientes
- **¿Se puede fraccionar una cuota extraordinaria?** Recomendación: sí, de 1 (por defecto) a 12 plazos
  mensuales iguales para todos los hermanos de la cuota, desde la fecha de cargo. Alternativa: siempre
  un único recibo (más simple; quien quiera repartirlo crea varias cuotas).

## Hecho cuando
- Una cuota extraordinaria emitida crea un recibo por hermano (y plazo) en la misma tabla, numeración
  y estado que los ordinarios, de modo que S30 los incluirá en la remesa junto a los ordinarios sin
  cambios.
- Emitir dos veces no duplica (con concurrencia probada).
- Crear, emitir, añadir, quitar y retirar funcionan de punta a punta con permisos y acceso cruzado
  probados; CI verde.
