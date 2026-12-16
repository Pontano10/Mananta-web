# S29 · Cobros manuales y estados de los recibos

**Épica:** E6 · **Depende de:** S27, S28 · **Estado:** pendiente

## Objetivo
Que Tesorería registre los **cobros en efectivo o por transferencia** (también parciales), **anule**
recibos con motivo, descargue el **recibo en PDF** y vea la **lista de pendientes y morosidad** por
pagador, de modo que cada recibo tenga un estado fiable y que S30 solo remese lo que de verdad está
pendiente.

## Leer antes
ESPECIFICACION §7 (cobros manuales, pagador) · PREGUNTAS §25 (cobros por otras vías: sí) · ficha S27
(tabla `recibo`, bloqueo por entidad, `recibos_con_movimientos`) · ficha S28 (recibos extraordinarios en
la misma tabla) · S19 (PDF con PDFBox y Helvetica) · S18 (Excel con fastexcel) · S26 (`limite_ventana`).

## Alcance
- Incluye:
  - **Estados del recibo:** `PENDIENTE` → `PARCIAL` (cobrado en parte) → `COBRADO`; y `ANULADO`.
    El estado lo calcula el servicio a partir de los cobros vigentes; nunca lo manda el navegador.
    S30 añadirá `REMESADO` y S31 `DEVUELTO`.
  - **Registrar un cobro** de un recibo: fecha (por defecto hoy, no futura), importe (por defecto lo
    pendiente; 0,01 hasta lo pendiente, sin sobrepago), medio `EFECTIVO` o `TRANSFERENCIA` y nota
    opcional (≤ 200, por ejemplo la referencia de la transferencia). Varios cobros parciales hasta
    completar el importe.
  - **Cobro conjunto de un pagador:** marcar varios recibos pendientes del **mismo pagador** y cobrarlos
    de una vez por su importe pendiente (el caso típico: el padre paga en ventanilla los recibos de sus
    hijos). Crea un cobro por recibo con la misma fecha, medio y nota. Máximo 100 recibos.
  - **Anular un cobro** mal registrado (confirmación y motivo obligatorio ≤ 300): no se borra; queda
    anulado con motivo, fecha y usuario, y el recibo recalcula su estado.
  - **Anular un recibo** (confirmación y motivo obligatorio ≤ 300): solo si no tiene cobros vigentes
    (`409 recibo_con_cobros`: primero se anulan los cobros). Conserva su número (sin huecos) y deja de
    contar como pendiente. Un recibo anulado no se puede cobrar ni «desanular» (si fue un error, se
    vuelve a generar o emitir).
  - **Anular pendientes de un hermano de baja:** en su ficha, aviso «Tiene N recibos pendientes por
    X €» y botón «Anular pendientes» con motivo propuesto «Baja del hermano» (no automático al dar de
    baja; S27 ya decidió que la baja no toca recibos).
  - **Detalle del recibo** (desde el listado y la ficha del hermano): datos, importe, cobrado,
    pendiente, estado, cobros (vigentes y anulados) y acciones.
  - **Listado de recibos (S27):** columnas de estado y pendiente; filtro **estado** en la URL
    (pendientes, cobrados en parte, cobrados, anulados); selección para cobro conjunto.
  - **Recibo en PDF** (A4, PDFBox, Helvetica): nombre y logotipo de la entidad, número, concepto,
    periodo o fecha de cargo, hermano, pagador, importe, cobros y marca «COBRADO» o «ANULADO». Sin
    DNI ni IBAN. Uno o varios seleccionados (≤ 200, uno por página) en un solo PDF.
  - **Pendientes y morosidad** (`/gestion/tesoreria/morosidad`): por pagador, número de recibos
    vencidos, importe pendiente y fecha del más antiguo; filtros ejercicio y «vencidos a fecha» (por
    defecto hoy; vencido = fecha de cargo o inicio del periodo anterior o igual a esa fecha), con el
    total arriba. Al pulsar un pagador se ven sus recibos pendientes con «Cobrar» conjunto.
    Exportación a Excel con las mismas columnas.
  - **Lo que bloquea `recibos_con_movimientos`:** a partir de ahora cuenta como movimiento cualquier
    recibo que no esté `PENDIENTE` **o** que tenga algún cobro, aunque esté anulado (deshacer la última
    generación de S27, quitar o retirar extraordinarias de S28).
  - **Para S30:** `RecibosService.remesables(...)` devuelve solo recibos `PENDIENTE`, sin cobros
    vigentes y con forma de pago `DOMICILIACION`. Un recibo cobrado, cobrado en parte o anulado no
    entra en una remesa.
  - Auditoría: `recibo.cobrar`, `recibo.cobro_conjunto`, `recibo.cobro_anular`, `recibo.anular`,
    `recibo.anular_baja` (número de recibos e importes, sin datos personales). La descarga del PDF y
    la exportación de morosidad se auditan (`recibo.pdf`, `morosidad.exportar`).
- No incluye:
  - Remesa SEPA (S30), devoluciones (S31), portal «mis recibos» (S32).
  - Apunte automático en el libro de ingresos (S33: se enganchará a los cobros vigentes de esta tabla).
  - Recordatorios de impago por correo, recargos o intereses de demora.
  - Pago en línea con tarjeta.
  - Cobrar un recibo en parte por remesa y en parte a mano (un recibo en parte cobrado se termina de
    cobrar a mano).

## Diseño

### Migración `V25__cobros_y_estados.sql`
- `recibo`: `ck_recibo_estado` pasa a `('PENDIENTE','PARCIAL','COBRADO','ANULADO')`; nuevas columnas
  `importe_cobrado NUMERIC(12,2) NOT NULL DEFAULT 0` (CHECK `0 ≤ importe_cobrado ≤ importe`),
  `anulado TIMESTAMPTZ`, `anulado_por UUID` (FK usuario), `motivo_anulacion VARCHAR(300)` y
  `version BIGINT NOT NULL DEFAULT 0`; CHECK de coherencia (`ANULADO` ⇔ `anulado` y motivo no nulos;
  `ANULADO` ⇒ `importe_cobrado = 0`). Índice `(entidad_id, estado, pagador_id)`.
- `cobro (id, entidad_id, recibo_id, fecha DATE, importe NUMERIC(12,2) CHECK > 0, medio VARCHAR(15)
  ('EFECTIVO','TRANSFERENCIA'), nota VARCHAR(200), lote_id UUID NULL, creado, creado_por, anulado,
  anulado_por, motivo_anulacion VARCHAR(300))`; `UNIQUE (entidad_id, id)`; FK compuesta
  `(entidad_id, recibo_id)` → `recibo`, **sin** `ON DELETE CASCADE` (un recibo con cobros no se borra);
  índices `(entidad_id, recibo_id)` y `(entidad_id, fecha)`. `lote_id` agrupa los cobros de un cobro
  conjunto. Sin editar `V23` ni `V24`.

### Backend (paquete `tesoreria`)
- `CobrosService`: cobrar, cobro conjunto, anular cobro, anular recibo, anular pendientes de un
  hermano. Cada operación bloquea las filas de los recibos (`SELECT … FOR UPDATE`) y comprueba la
  `version` enviada por el cliente: un doble clic o dos personas a la vez dan `409 conflicto` y nunca
  un doble cobro. Recalcula `importe_cobrado` y `estado` en la misma transacción.
- `ReciboPdfService` (PDFBox, sin WebP: logotipo PNG/JPEG o sin logotipo) y `MorosidadService`
  (consulta agregada indexada; Excel con fastexcel).
- Los hermanos y pagadores se leen solo por los servicios del censo (`ContactosCensoService`,
  `CuotasCensoService`).

| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /api/tesoreria/recibos?…&estado=` | TESORERIA:VER | 400 |
| `GET /api/tesoreria/recibos/{id}` (detalle con cobros) | TESORERIA:VER | 404 |
| `POST /api/tesoreria/recibos/{id}/cobros` `{fecha, importe, medio, nota, version}` | TESORERIA:EDITAR | 404, 400, 409 `recibo_no_cobrable`, 409 conflicto, 422 `importe_excede_pendiente`, 422 `fecha_no_valida` |
| `POST /api/tesoreria/cobros/conjunto` `{recibos:[{id, version}], fecha, medio, nota}` | TESORERIA:EDITAR | 400, 409 `recibo_no_cobrable`, 409 conflicto, 422 `pagadores_distintos`, 422 `recibo_no_encontrado` |
| `POST /api/tesoreria/cobros/{id}/anulacion` `{motivo}` | TESORERIA:EDITAR | 404, 409 `cobro_ya_anulado` |
| `POST /api/tesoreria/recibos/{id}/anulacion` `{motivo, version}` | TESORERIA:EDITAR | 404, 409 `recibo_con_cobros`, 409 `recibo_ya_anulado`, 409 conflicto |
| `POST /api/tesoreria/hermanos/{id}/recibos-pendientes/anulacion` `{motivo}` | TESORERIA:EDITAR | 404, 409 `hermano_no_de_baja` |
| `GET /api/tesoreria/recibos/{id}/pdf` | TESORERIA:VER | 404, 429 |
| `POST /api/tesoreria/recibos/pdf` `{recibos:[…]}` (≤ 200) | TESORERIA:VER | 400, 422 `recibo_no_encontrado`, 429 |
| `GET /api/tesoreria/morosidad?ejercicio=&hasta=&pagina=` | TESORERIA:VER | 400 |
| `GET /api/tesoreria/morosidad/{pagadorId}` (sus pendientes) | TESORERIA:VER | 404 |
| `GET /api/tesoreria/morosidad/excel?…` | TESORERIA:VER | 400, 429 |

- `recibo_no_cobrable`: el recibo está `COBRADO` o `ANULADO`. Fecha futura o anterior al 1 de enero del
  ejercicio anterior → `422 fecha_no_valida`.
- IDs de otra entidad: 404 en la ruta y `422 recibo_no_encontrado` en el cuerpo (iguales que «no
  existe», sin enumeración).
- PDF y Excel: 30 descargas por minuto y usuario (`limite_ventana` de S26).

### Frontend
- **Recibos:** columna «Estado» con etiqueta de color **y texto** (no solo color), columna «Pendiente»,
  filtro «Estado», casillas para seleccionar y barra «Cobrar seleccionados» / «Descargar PDF».
- **Detalle del recibo** (`/gestion/tesoreria/recibos/:id`): resumen, lista de cobros (los anulados
  tachados con su motivo) y botones «Registrar cobro», «Anular recibo», «Descargar PDF».
- **Diálogo de cobro:** fecha, importe (`inputmode="decimal"`, formato español, por defecto lo
  pendiente), medio (radios Efectivo / Transferencia) y nota; en el conjunto, la lista de recibos y el
  total. Mensaje final «Cobro registrado: 45,00 €».
- **Anulaciones:** diálogo de confirmación con motivo obligatorio y texto claro de lo que pasa.
- **Morosidad:** entrada de menú «Morosidad» en Tesorería (hija de la ruta con guarda), tabla por
  pagador con total, estado vacío («No hay recibos pendientes vencidos») y «Exportar a Excel».
- **Ficha del hermano («Cuota y recibos»):** estado y pendiente de cada recibo; aviso y «Anular
  pendientes» si está de baja.
- Textos en `es.json`; códigos nuevos en `CODIGOS_CONOCIDOS` de `error-api.ts`.

## Pruebas obligatorias
- **Estados:** cobro total → `COBRADO`; parciales → `PARCIAL` y luego `COBRADO`; anular un cobro
  devuelve a `PARCIAL` o `PENDIENTE`; sobrepago → 422; cobrar `COBRADO`/`ANULADO` → 409.
- **Concurrencia:** dos cobros simultáneos con la misma `version` → uno entra y el otro `409`; nunca
  `importe_cobrado > importe`.
- **Cobro conjunto:** todos del mismo pagador; uno de otro pagador o ya cobrado → nada se registra.
- **Anulación:** con cobros vigentes → 409; sin ellos → `ANULADO` con motivo; anular pendientes de un
  hermano activo → 409 `hermano_no_de_baja`.
- **Bloqueos de S27/S28:** deshacer generación, quitar y retirar extraordinarias → `409
  recibos_con_movimientos` si hay un cobro, aunque esté anulado.
- **Remesables:** cobrado, parcial, anulado y ventanilla no aparecen («hecho cuando»).
- **Morosidad:** agrupa por pagador, excluye anulados y cobrados, respeta «vencidos a fecha».
- **PDF:** se genera con y sin logotipo, contiene número e importe y no contiene DNI ni IBAN.
- **Autorización:** VER consulta, descarga y ve morosidad pero no cobra ni anula; NINGUNO → 403;
  matriz automática S14.
- **Acceso cruzado:** usuario de A no ve, cobra, anula ni descarga recibos o cobros de B (404/422).
- **Migración** con Testcontainers: CHECK de estado e importe cobrado, FK compuesta sin cascada; los
  recibos de S27/S28 siguen válidos con `importe_cobrado = 0`.
- Frontend: servicio y componentes con lógica (importe por defecto, total del conjunto, filtros);
  e2e generar → cobrar en parte → completar → ver «Cobrado» y morosidad; axe sin fallos.

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** permisos declarados por endpoint; entidad de la sesión.
- **Manipulación:** importe, fecha y estado calculados y validados en servidor; los cobros no se
  editan ni borran, se anulan con motivo.
- **Repudio:** auditoría de cada cobro y anulación con importes y usuario.
- **Divulgación:** PDF y respuestas sin DNI ni IBAN; IDs de otra entidad dan 404/422 iguales.
- **Denegación de servicio:** límites de 100 recibos por cobro conjunto, 200 por PDF y 30 descargas/min.
- **Integridad entre entidades:** FK compuestas `(entidad_id, id)` en cobro y recibo.

## Decisiones (propuestas, pendientes de confirmar)
- Estado `PARCIAL` propio (en lugar de «pendiente con algo cobrado»), para filtrar y para S30.
- Un recibo cobrado en parte **no** entra en remesa: el resto se cobra a mano.
- Los cobros no se borran: se anulan con motivo. Un recibo con cobros vigentes no se anula.
- La baja de un hermano **no** anula sus recibos sola: botón «Anular pendientes» en su ficha.
- Sin sobrepago ni saldo a favor.

## Hecho cuando
- Un recibo cobrado (o en parte, o anulado) no aparece en `remesables()` ni se puede incluir en una
  remesa.
- Cobrar, cobrar en conjunto, anular cobros y recibos, descargar PDF y consultar morosidad funcionan de
  punta a punta con permisos y acceso cruzado probados; CI verde.
