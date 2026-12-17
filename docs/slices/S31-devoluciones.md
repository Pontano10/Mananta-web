# S31 · Devoluciones de adeudos SEPA

**Épica:** E6 · **Depende de:** S30 (remesas), S29 (cobros y estados), D-2 · **Estado:** hecho

## Objetivo
Que Tesorería registre en pocos clics los **recibos que el banco devuelve** de una remesa ya cargada,
**importando el fichero de devoluciones del banco** o marcándolos a mano, con el **motivo** de cada
devolución, **gastos de devolución opcionales** y un **nuevo intento de cobro** (otra remesa o cobro en
ventanilla). Importar dos veces el mismo fichero no cambia nada.

## Leer antes
ESPECIFICACION §7 (remesas, pagador) · ARQUITECTURA §9 (remesa SEPA) · ficha S30 (`remesa`,
`remesa_adeudo`, `end_to_end_id`, `msg_id`, carga con cobros `DOMICILIACION`) · ficha S29 (estados del
recibo, anulación de cobros con motivo) · ficha S28 (tipos de recibo) · ADR-0006 (cifrado).

**Normas (vigentes a 2026-12):**
- EPC **SDD Core Rulebook 2025 v1.0** (R-transactions: *reject*, *return*, *refund*) y sus
  *Implementation Guidelines* cliente-banco: el banco del acreedor informa con el mensaje
  **pain.002** (*Customer Payment Status Report*).
- AEB, *Órdenes en formato ISO 20022 para emisión de adeudos directos SEPA – esquema básico*
  (versión octubre 2025): mensaje de **rechazos y devoluciones** al acreedor en pain.002.
- Códigos de motivo ISO 20022 *ExternalStatusReason1Code* que usa el SDD (AC01, AC04, AC06, AG01, AG02,
  AM04, AM05, BE05, CNOR, DNOR, FF01, MD01, MD02, MD06, MD07, MS02, MS03, RC01, RR01–RR04, SL01, FOCR…).

## D-2 · Formato del fichero (pendiente de confirmar con el banco)
Víctor aún no tiene el fichero de devoluciones de su banco. Decisión por defecto (anotada en
`decisiones-por-defecto.md`): se admite el **pain.002 estándar** en sus dos versiones habituales,
**`pain.002.001.03`** (la que aún entregan la mayoría de bancos españoles) y **`pain.002.001.10`** (la
pareja de `pain.008.001.08`). El lector se apoya en los campos comunes (`OrgnlMsgId`,
`OrgnlEndToEndId`, `TxSts`, `StsRsnInf/Rsn/Cd`, `OrgnlTxRef/Amt`), así que añadir otra versión es
cambiar una clase y sus pruebas.
- **No incluye** (de momento): `camt.054` (aviso de adeudo en cuenta) ni el antiguo cuaderno 19 de
  longitud fija. Si el banco solo da uno de ellos, se añade un lector más sin tocar el resto.
- Para remesas en **envío manual** (S30), que no tienen fichero de vuelta, y para cualquier banco, existe
  siempre el **marcado manual** de devoluciones.
- Recomendación: pedir al banco un fichero de devoluciones de ejemplo (con datos ficticios) y añadirlo
  como prueba.

## Alcance
- Incluye:
  - **Importar fichero de devoluciones** (en la pantalla `/gestion/tesoreria/devoluciones`, junto al historial), en dos pasos:
    1. **Subir** el XML (≤ 5 MB). Se analiza sin aplicar nada.
    2. **Vista previa:** por cada devolución reconocida, remesa, pagador, recibos, importe, código y
       motivo en español y fecha; aparte, **incidencias** que no se aplicarán y por qué (remesa o adeudo
       no encontrado, importe distinto del adeudo, adeudo ya devuelto, remesa no cargada, rechazo de la
       remesa completa). Opción **«Cargar gastos de devolución»** con el importe por defecto de la
       configuración (editable). Botón **Aplicar**.
  - **Correspondencia:** `OrgnlMsgId` = `remesa.msg_id` y `OrgnlEndToEndId` =
    `remesa_adeudo.end_to_end_id`, **siempre dentro de la entidad activa** (un identificador de otra
    entidad sale como «no encontrado», igual que uno inventado). Solo cuentan transacciones con
    `TxSts = RJCT` (en `.001.03` también sin `TxSts` si hay motivo); `ACCP`, `ACSC`, `PDNG` se ignoran.
    Un rechazo de grupo (`GrpSts = RJCT`) es una incidencia: la remesa entera se anula con la acción
    de S30.
  - **Marcar devolución a mano** desde el detalle de una remesa cargada: por adeudo, con motivo (lista de
    códigos con texto en español, por defecto «MS02 · Motivo no especificado por el deudor»), fecha
    (por defecto hoy) y gastos opcionales. Es la vía para remesas en envío manual.
  - **Efecto de una devolución** (por adeudo, en una sola transacción y con el bloqueo por entidad):
    - El adeudo queda **DEVUELTO** con código, fecha, origen (importación o manual) y quién.
    - En cada recibo del adeudo se **anula el cobro `DOMICILIACION`** con motivo «Devolución <código>»
      (como en S29: nunca se borra) y el recibo pasa al estado nuevo **`DEVUELTO`** (importe cobrado 0,
      sin `remesa_id` vivo; conserva el enlace al adeudo devuelto para el historial).
    - La remesa sigue `CARGADA`; su detalle y el listado muestran adeudos devueltos e importe devuelto.
    - El mandato no se cancela solo. Con motivos que indican cuenta o mandato inválidos (AC01, AC04,
      AC06, AG01, MD01, MD02, MD07) el detalle muestra un aviso «Revise el mandato o la cuenta del
      pagador» con enlace a la ficha.
  - **Gastos de devolución (opcionales):** importe por defecto en la configuración de Tesorería
    (`0` = no se proponen), editable en cada importación o marcado. Si se cargan, se crea **un recibo
    nuevo de tipo `GASTOS_DEVOLUCION`** por adeudo devuelto, a nombre del pagador, pendiente, con
    concepto «Gastos de devolución del cargo …» y numeración normal de recibos. Los gastos se crean
    domiciliados, pero esperan con el resto: un pagador con recibos devueltos sin resolver queda fuera de la
    vista previa de la remesa (motivo `RECIBOS_DEVUELTOS`). Así el recibo original
    no cambia de importe y los gastos se cobran o anulan por separado.
  - **Nuevo intento de cobro:** un recibo `DEVUELTO` **no entra solo** en la siguiente remesa (evita
    repetir cargos que volverán a fallar). Desde el listado de recibos o el detalle de la remesa:
    - **«Volver a remesar»** (uno o varios): el recibo pasa a `PENDIENTE` y la vista previa de S30 lo
      propone de nuevo (con `RCUR`, porque el mandato ya tuvo un adeudo). Con los motivos de cuenta o
      mandato inválidos pide confirmación expresa.
    - **Cobro en ventanilla:** los cobros manuales de S29 admiten recibos `DEVUELTO` (pasan a
      `PARCIAL`/`COBRADO`).
    - **Anular** el recibo con motivo, como en S29.
  - **Idempotencia:**
    - Cada fichero importado se guarda como **huella SHA-256** por entidad (no se guarda el fichero:
      lleva datos bancarios del deudor). Subir el mismo fichero otra vez responde «Este fichero ya se
      importó el <fecha>» y no cambia nada.
    - Además, un adeudo ya devuelto nunca se devuelve dos veces (otro fichero que lo repita lo muestra
      como incidencia «ya devuelto»), y aplicar exige que la vista previa siga igual
      (`409 devoluciones_cambiadas` si algo cambió entre medias).
  - **Historial de importaciones** (`/gestion/tesoreria/devoluciones`): fecha, fichero, formato,
    devoluciones aplicadas, incidencias e importe; paginado.
  - **Configuración:** «Gastos de devolución por defecto» junto a «Forma de envío por defecto» de S30.
  - **Listado de recibos:** filtro y etiqueta «Devuelto» con el motivo; morosidad de S29 cuenta los
    devueltos como pendientes.
  - Auditoría: `devolucion.importar`, `devolucion.marcar`, `recibo.volver_a_remesar` (remesa, número de
    devoluciones, importe y códigos; nunca IBAN ni nombres).
  - Textos y tabla de motivos en `es.json`; códigos de error nuevos en `CODIGOS_CONOCIDOS`.
- No incluye:
  - `camt.054` y cuaderno 19 de longitud fija (ver D-2).
  - Rechazos antes de cargar la remesa: si el banco rechaza adeudos de una remesa aún `GENERADA`, se
    marca primero como cargada en su fecha de cobro y luego se importan (incidencia «remesa no cargada»
    con ese consejo). Rechazo total: se anula la remesa (S30).
  - Reintento automático, avisos por correo al hermano, cancelación automática del mandato.
  - Apuntes contables de la devolución y de los gastos (S33).
  - Devoluciones de la remesa de Mananta a las entidades (S39).

## Diseño
**Migración `V27__devoluciones.sql`:**
- `devolucion_importacion (id, entidad_id, huella VARCHAR(64), formato VARCHAR(20), nombre_fichero
  VARCHAR(200), devoluciones INTEGER, incidencias INTEGER, importe NUMERIC(12,2), creado, creado_por)`;
  único `(entidad_id, huella)`; índice `(entidad_id, creado DESC)`.
- `remesa_adeudo`: `devuelto TIMESTAMPTZ`, `devuelto_por UUID`, `fecha_devolucion DATE`,
  `motivo_devolucion VARCHAR(4)`, `origen_devolucion` IMPORTACION/MANUAL,
  `devolucion_importacion_id UUID` (FK compuesta con `entidad_id`), `recibo_gastos_id UUID`; `CHECK` de
  coherencia (todo nulo o todo informado, código `^[A-Z0-9]{4}$`).
- `remesa`: `devueltos INTEGER NOT NULL DEFAULT 0`, `importe_devuelto NUMERIC(12,2) NOT NULL DEFAULT 0`.
- `recibo`: `ck_recibo_estado` añade `DEVUELTO` (`importe_cobrado = 0`, sin `remesa_id`); `tipo` pasa a
  `VARCHAR(20)` y `ck_recibo_tipo` añade `GASTOS_DEVOLUCION`. El motivo de un recibo devuelto sale de
  `remesa_recibo` + `remesa_adeudo` (sin columna nueva).
- `cuota_configuracion.gastos_devolucion NUMERIC(12,2) NOT NULL DEFAULT 0` (`CHECK` 0–100).

**Backend** (`tesoreria`, paquete de remesas):
- `LectorPain002` (puro, sin BD: bytes → lista de devoluciones e incidencias de formato), con el
  parser XML endurecido (sin DTD ni entidades externas, XXE imposible), espacio de nombres
  `pain.002.001.03` o `.001.10` (otro → `422 formato_no_admitido`).
- `MotivosDevolucion`: código → clave de texto y si indica cuenta/mandato inválidos.
- `DevolucionesService`: analizar (vista previa, sin escribir), aplicar (bloqueo por entidad,
  `FOR UPDATE` de adeudos y recibos, comprueba huella y vista previa), marcar a mano, volver a remesar.
  Usa `CobrosService` para anular los cobros y `NumeradorRecibos` para los gastos.

**API** (todo `TESORERIA`):

| Método y ruta | Permiso | Errores |
|---|---|---|
| `POST /api/tesoreria/devoluciones/analisis` (multipart) | EDITAR | 413 `fichero_demasiado_grande`, 422 `formato_no_admitido`, `demasiadas_filas`, 400 `fichero_no_valido`, 429 |
| `POST /api/tesoreria/devoluciones` (multipart + `huella`, `totalEsperado`, `gastos`) | EDITAR | 409 `fichero_ya_importado`, `devoluciones_cambiadas`, `fichero_distinto`; los anteriores |
| `GET /api/tesoreria/devoluciones?pagina` | VER | — |
| `POST /api/tesoreria/remesas/{id}/adeudos/{adeudoId}/devolucion` `{motivo, fecha, gastos}` | EDITAR | 404, 409 `remesa_no_cargada`, `adeudo_ya_devuelto`; 422 `motivo_invalido`, `fecha_invalida` |
| `POST /api/tesoreria/recibos/volver-a-remesar` `{recibos[], confirmado}` (≤ 500) | EDITAR | 409 `recibo_no_devuelto`; 422 `confirmacion_requerida` |
| `GET/PUT /api/tesoreria/remesas/configuracion` (+ `gastosDevolucion`) | VER / EDITAR | 422 |

Límites: 5 MB y 10 análisis/min por persona; 5.000 transacciones por fichero.

**Frontend:** en «Remesas», botón «Importar devoluciones» y pestaña «Devoluciones»; pantalla de dos
pasos con estados de carga/vacío/error; en el detalle de la remesa, columna «Devuelto» y acción
«Marcar devuelto» (diálogo con motivo, fecha y gastos); en recibos, filtro «Devueltos» y acción
«Volver a remesar» con confirmación.

## Pruebas obligatorias
- **Lector:** ficheros pain.002 `.001.03` y `.001.10` de ejemplo (datos ficticios) con devoluciones,
  aceptaciones mezcladas, rechazo de grupo, importes distintos y códigos desconocidos; XML con DTD o
  entidad externa → rechazado; espacio de nombres ajeno → `formato_no_admitido`.
- **Idempotencia:** importar dos veces el mismo fichero → la segunda no cambia nada (recibos, cobros,
  gastos y totales idénticos); dos aplicaciones simultáneas → una aplica y la otra `409`; otro fichero
  con un adeudo ya devuelto → incidencia, sin cambios.
- **Efecto:** cobro `DOMICILIACION` anulado con motivo, recibo `DEVUELTO`, totales de la remesa;
  adeudo con tres recibos (pagador y dependientes) → los tres devueltos.
- **Gastos:** con gastos → un recibo `GASTOS_DEVOLUCION` por adeudo al pagador; sin gastos → ninguno.
- **Reintento:** `DEVUELTO` no sale en la vista previa de S30; tras «volver a remesar» sí, con `RCUR`;
  motivo de cuenta inválida exige confirmación; cobro manual de un `DEVUELTO` funciona.
- **Marcado manual** en remesa manual y en remesa de fichero; remesa no cargada → `409`.
- **Autorización:** VER no analiza, no aplica, no marca ni reintenta; sin TESORERIA → 403 (matriz S14).
- **Acceso cruzado:** un fichero con `MsgId`/`EndToEndId` de la entidad B importado desde A → todo
  «no encontrado» y nada cambia en B; A no marca adeudos ni reintenta recibos de B adivinando IDs.
- **Migración** con Testcontainers (PostgreSQL 18). Frontend: specs de la importación y del diálogo;
  e2e importar fichero → vista previa → aplicar → volver a remesar.

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** permisos por endpoint; todo lo que cambia exige EDITAR.
- **Manipulación:** el servidor vuelve a analizar el fichero al aplicar y compara huella y total; el
  navegador no manda importes ni estados.
- **Repudio:** auditoría de importar, marcar y volver a remesar.
- **Divulgación:** no se guarda el fichero (solo su huella); nada de IBAN ni nombres en logs ni en la
  auditoría; cruce siempre dentro de la entidad activa.
- **Denegación de servicio:** 5 MB, 5.000 transacciones, 10/min; parser sin DTD (sin «billion laughs»).
- **Integridad financiera:** un adeudo se devuelve una sola vez; el recibo nunca queda cobrado y devuelto
  a la vez (`CHECK` + transacción).

## Hecho cuando
- Importar el mismo fichero de devoluciones dos veces no cambia nada.
- Un adeudo devuelto deja sus recibos en `DEVUELTO` con su motivo y el cobro anulado, con gastos solo si
  se piden.
- Un recibo devuelto se puede volver a remesar o cobrar en ventanilla.
- Autorización y acceso cruzado probados.
