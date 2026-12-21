# S39 · Cobro mensual a las entidades por remesa SEPA

**Épica:** E9 · **Depende de:** S38 (planes, `activa_desde`), S30 (generador pain.008) · **Estado:** hecho

## Objetivo
Que Mananta cobre cada mes a las entidades su cuota con **una remesa SEPA** propia: el SuperAdmin pone una vez
los datos de Mananta como acreedor, registra el mandato de cada entidad y, cada mes, genera con unos clics el
fichero pain.008 con un cargo por entidad. Después lo marca como cargado, anota las devoluciones que lleguen y
decide qué hacer con cada cuota devuelta. La entidad ve en su Configuración su domiciliación y sus cuotas.

## Leer antes
Backlog S39 · ficha S38 (planes, `activa_desde`, `SuscripcionService`) · ficha S30 (fechas TARGET, FRST/RCUR,
XSD, cifrado del XML) · ficha S31 (motivos de devolución) · ADR-0006 (cifrado en columna).

## Decisiones ya tomadas (backlog, 2026-12-22)
- El importe es el del plan (**IVA incluido**) según los hermanos activos **al generar la remesa**; se congela en la cuota.
- **Sin prorrateo.** Se cobra desde el **primer mes completo que empieza en `activa_desde` o después**
  (activa el 1 de marzo → cobra marzo; activa el 2 de marzo → cobra desde abril).
- D-4 (banco) no bloquea: caracteres, versión y BIC siguen como en S30.
- Los datos de Mananta como acreedor los pone el SuperAdmin en la aplicación.

## Alcance
- Incluye:
  - **Datos de Mananta como acreedor** (pestaña «Cobros»): titular (≤ 70), IBAN (cifrado; en pantalla solo los
    4 últimos) e identificador de acreedor SEPA español (validado). Sin ellos no se generan remesas
    (`422 datos_acreedor_incompletos`).
  - **Mandato de cada entidad** (ficha de la entidad, bloque «Domiciliación»): titular (por defecto el nombre de la
    entidad), IBAN (cifrado, 4 últimos en pantalla), referencia (sugerida `MNT-<SLUG>-01`, editable, única) y
    fecha de firma (no futura). Esquema **CORE**. Uno vigente por entidad (`409 mandato_vigente_existe`); se
    **cancela** con motivo y queda en el historial. Para cambiar de cuenta: cancelar y registrar otro (vuelve a
    salir `FRST`). Caduca a los **36 meses** sin cobros, como los de los hermanos.
  - **Cuota mensual** (`suscripcion_cuota`): una por entidad y mes, como mucho (único `(entidad, mes)`), con el
    importe, el plan, el tramo y los hermanos del momento en que se generó. Estados `PENDIENTE` → `REMESADA` →
    `COBRADA`, `DEVUELTA` o `ANULADA`.
  - **Nueva remesa** (`/plataforma/cobros/nueva`): se elige el **mes** (de cualquier mes pasado al siguiente al
    actual; por defecto el siguiente si estamos a partir del día 20, si no el actual) y la **fecha de cobro**
    (mismas reglas que S30: día hábil TARGET, mínimo hoy + 2 hábiles, máximo un año).
    - **Vista previa:** un cargo por entidad con sus cuotas (la del mes y las pendientes de meses anteriores),
      importe, secuencia FRST/RCUR, referencia del mandato e IBAN enmascarado; y las **entidades que no entran y
      por qué**: en prueba, suspendida, todavía no le toca (cobra desde el mes X), sin plan, cuota de 0 €, sin
      mandato, mandato caducado, tiene cuotas devueltas sin resolver, ya tiene la cuota de ese mes.
    - Se pueden **desmarcar entidades**: no se les crea la cuota de ese mes (se podrá cobrar en otra remesa).
    - **Generar:** bloqueo global, se recalcula todo y se exige el mismo total (`409 cuotas_cambiadas`); se crean
      las cuotas del mes, todas pasan a `REMESADA` y se genera el **XML pain.008.001.08 validado contra el XSD**
      (el mismo generador de S30, movido a `comun.sepa`). Referencia `MAN-2027-0001`. XML cifrado en BD.
    - Concepto: «Cuota Mananta <entidad> <meses>» (p. ej. «Cuota Mananta Corporación X 01/2027»).
  - **Remesas** (listado paginado y detalle): **descargar el XML** (idéntico, auditado, 20/min),
    **marcar como cargada** (desde la fecha de cobro: cuotas `COBRADA` por domiciliación y el mandato queda usado,
    con lo que el siguiente sale `RCUR`) y **anular** (solo generada, motivo; las cuotas vuelven a `PENDIENTE` y
    entran en la remesa siguiente; si ya se descargó o llegó la fecha, pide confirmar como en S30).
  - **Devoluciones (marcado manual):** en una remesa cargada, «Marcar devuelto» en un cargo con fecha y motivo
    (códigos SEPA de S31). Sus cuotas pasan a `DEVUELTA`.
  - **Cuotas por resolver** (pestaña «Cobros», y en la ficha de cada entidad): pendientes y devueltas, con tres
    acciones: **volver a cobrar** (la devuelta pasa a pendiente y entra en la remesa siguiente), **cobrada por
    transferencia** (con fecha) y **anular** (no se cobra ese mes; motivo obligatorio).
  - **La entidad ve** en Configuración → Suscripción (`CONFIGURACION:VER`): su domiciliación (titular, IBAN
    enmascarado, referencia y fecha del mandato), el acreedor (Mananta, identificador) y sus últimas 24 cuotas con
    su estado. Nunca las de otra entidad.
  - **Auditoría:** `suscripcion.acreedor`, `suscripcion.mandato_crear|cancelar` (en la entidad),
    `suscripcion_remesa.generar|descargar|cargar|anular|devolucion`, `suscripcion_cuota.reintentar|cobrar|anular`.
    Nunca IBAN.
- No incluye: avisos de impago y suspensión (S40); importar el fichero de devoluciones del banco (se marca a mano:
  son pocas entidades); envío manual (relación para teclear); facturas (fuera de la aplicación); B2B; BIC.

## Diseño
**Migración `V35__cobro_suscripciones.sql`** (tablas de plataforma del módulo `suscripcion`, con `JdbcClient`):
- `suscripcion_configuracion` + `acreedor_nombre`, `acreedor_iban_cifrado`, `acreedor_iban_final`, `acreedor_id`.
- `suscripcion_mandato (id, entidad_id, referencia UNIQUE, titular, iban_cifrado, iban_final, fecha_firma,
  estado VIGENTE/CANCELADO, fecha_ultimo_cobro, motivo_cancelacion, creado, creado_por, cancelado)`; único parcial
  `(entidad_id) WHERE estado = 'VIGENTE'`.
- `suscripcion_remesa (id, anio, numero, referencia, mes, fecha_cobro, estado, adeudos, cuotas, total, msg_id,
  xml_cifrado, xml_huella, devueltos, importe_devuelto, creado/por, descargada, cargada/por, anulada/por,
  motivo_anulacion)`; únicos `(anio, numero)`, `msg_id`.
- `suscripcion_adeudo (id, remesa_id, orden, entidad_id, mandato_id, mandato_referencia, secuencia, titular,
  iban_final, end_to_end_id, concepto, importe, devuelto_fecha, devuelto_motivo)`; único `(remesa_id, entidad_id)`.
- `suscripcion_cuota (id, entidad_id, mes, importe, plan_nombre, tramo, hermanos, estado, remesa_id, adeudo_id,
  medio_cobro, fecha_cobro, motivo, creado, actualizado)`; único `(entidad_id, mes)`; índice por estado.

**Backend** (`suscripcion`): `AcreedorMananta`, `MandatosEntidadService`, `CobrosService` (vista previa, generar,
cargar, anular, devolución), `CuotasService` (acciones de cuota y vista de la entidad). `GeneradorPain008` y
`SecuenciaAdeudo` pasan a `comun.sepa` (públicos) para compartirlos con `tesoreria` sin cruzar módulos.

**API** (`@SoloSuperAdmin` salvo la última):
| Método y ruta | Qué hace | Errores |
|---|---|---|
| `GET/PUT /api/plataforma/cobros/acreedor` | Datos de Mananta como acreedor | 422 |
| `GET /api/plataforma/cobros/configuracion` | Mes y fechas sugeridos, si hay acreedor | |
| `GET/POST /api/plataforma/entidades/{id}/mandatos` · `POST …/{mandato}/cancelacion` | Mandatos de una entidad | 404, 409 `mandato_vigente_existe`, `referencia_duplicada`, 422 |
| `POST /api/plataforma/cobros/remesas/vista-previa` `{mes, fechaCobro}` | Vista previa | 422 `fecha_cobro_invalida`, `datos_acreedor_incompletos`, `sin_cuotas_cobrables` |
| `POST /api/plataforma/cobros/remesas` `{mes, fechaCobro, entidadesExcluidas, totalEsperado}` | Generar | 409 `cuotas_cambiadas`, 422 |
| `GET …/remesas?pagina` · `GET …/remesas/{id}` · `GET …/{id}/xml` | Listado, detalle, fichero | 404, 429 |
| `POST …/{id}/carga` · `POST …/{id}/anulacion` `{motivo, confirmado}` | Cargar, anular | 409 `remesa_no_generada`, `remesa_descargada`, 422 `antes_de_fecha_cobro` |
| `POST …/{id}/adeudos/{adeudo}/devolucion` `{fecha, motivo}` | Marcar devuelto | 409 `remesa_no_cargada`, `adeudo_ya_devuelto`, 422 |
| `GET /api/plataforma/cobros/cuotas?entidad&estado&pagina` | Cuotas (por resolver) | |
| `POST /api/plataforma/cobros/cuotas/{id}/reintento` · `/cobro` `{fecha}` · `/anulacion` `{motivo}` | Acciones | 409 `cuota_no_modificable`, 422 |
| `GET /api/entidad/suscripcion/cobros` (`CONFIGURACION:VER`) | Domiciliación y cuotas de la entidad activa | |

**Frontend:** pestaña «Cobros» en Plataforma (`/plataforma/cobros`: acreedor, remesas y cuotas por resolver;
`/plataforma/cobros/nueva`; `/plataforma/cobros/remesas/:id`), bloque «Domiciliación y cuotas» en la ficha de la
entidad y bloque de solo lectura en Configuración. Todo en `es.json`; códigos nuevos en `CODIGOS_CONOCIDOS`.

## Pruebas obligatorias
- Sin `superadmin` → 403 en toda la API de cobros, mandatos y cuotas (también la matriz automática de S14).
- `GET /api/entidad/suscripcion/cobros`: A ve su mandato y sus cuotas, nunca las de B; sin `CONFIGURACION:VER` → 403.
- **Primer mes:** activa el día 1 → cobra ese mes; activa el día 2 → desde el siguiente; en prueba y suspendida no.
- **Importe:** el del tramo con los hermanos activos al generar; queda congelado aunque cambie el plan después.
- **Idempotencia:** una cuota por entidad y mes; repetir la remesa del mismo mes no duplica; dos generaciones a la
  vez → una remesa; total distinto → 409.
- Excluidas sin mandato, con mandato caducado, con cuotas devueltas, sin plan y cuota 0; desmarcadas sin cuota.
- XML válido contra el XSD con FRST y RCUR; cargar → RCUR; anular → cuotas pendientes que entran en la siguiente
  remesa junto a la del mes.
- Devolución → cuotas devueltas; reintento, cobro por transferencia y anulación; acciones no válidas → 409.
- En BD ningún IBAN en claro; la descarga es idéntica byte a byte y se audita.
- Migración con PostgreSQL 18 (Testcontainers). Frontend: specs del bloque de mandato, nueva remesa y detalle.

## Amenazas (STRIDE breve)
- **Elevación:** todo bajo `/api/plataforma/**` con `@SoloSuperAdmin`; ArchUnit y matriz de S14.
- **Revelación:** IBAN cifrados y enmascarados; la entidad solo ve lo suyo, por la sesión y sin id en la ruta.
- **Manipulación:** el navegador manda mes, fecha, exclusiones y total esperado; importes y agrupación los calcula
  el servidor con bloqueo y único `(entidad, mes)`.
- **Repudio:** auditoría de acreedor, mandatos, remesas y cuotas.
- **Integridad financiera:** nunca un fichero que no valide; total que cuadra; una cuota no puede estar en dos
  remesas vivas.

## Decisiones por defecto (confirmadas por el responsable el 2026-12-22)
1. El mes por defecto es el siguiente a partir del día 20 (se cobra a primeros) y el actual antes.
2. Desmarcar una entidad no crea su cuota; anular una cuota la deja fuera para siempre (ese mes no se cobra).
3. Una entidad con cuotas devueltas sin resolver no entra en la remesa hasta que el SuperAdmin decida.
4. Devoluciones solo a mano (sin importar el fichero del banco) y solo fichero SEPA (sin envío manual).
5. Se cobra a entidades `ACTIVA` y `SOLO_LECTURA`; nunca en `PRUEBA` ni `SUSPENDIDA`.
6. Mandatos de las entidades en esquema CORE (no B2B), como los de los hermanos.

## Hecho cuando
- El SuperAdmin pone los datos de Mananta, registra el mandato de una entidad activa con plan, genera la remesa del
  mes, descarga un XML válido, la marca como cargada y la entidad ve su cuota cobrada.
