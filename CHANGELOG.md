# Cambios

## Sin publicar

- Logo nuevo de Mananta: en la palabra MANANTA, la Vieja Cuaresmera es una A y el muñidor de la campanita es la T. Se ve
  en la barra cuando no hay entidad activa; el icono de la pestaña y el de las pantallas de acceso es el muñidor.
  Versiones para fondo claro y oscuro en `frontend/public/`.
- Pantallas de auth-server con la marca de Mananta (logo, colores claros y oscuros y pie), definida en
  `config/auth-server/mananta.json`. En desarrollo la aplica el servicio `auth-marca` en cada `scripts/dev.sh`, sin
  borrar datos; en producción, al importar el fichero en el portal. Las de invitación y recuperación de contraseña llevan el nombre y
  el logo (`config/auth-server/pantallas/`), con los colores de auth-server.
- Desarrollo en Windows: el backend y sus pruebas arrancan también desde aplicaciones que aíslan `AppData`, y
  `scripts/dev-comprobar.sh --backend` envía bien las tildes en Git Bash.
- S44: protección de datos (RGPD). Migración `V44`. Exportación en JSON de los datos de un hermano (desde su ficha y
  desde el portal, «Descargar mis datos»), supresión con bloqueo de lo que la ley obliga a guardar (6 años desde la
  última operación) y anonimización automática después, purga del XML y los IBAN de las remesas a los 14 meses,
  registro de actividades de tratamiento en PDF, cláusula informativa en el portal y borradores legales en
  `docs/legal/`.
- S43: facturas emitidas con VeriFactu, **apagadas en toda la aplicación** (`MANANTA_FACTURACION_HABILITADA=false`): el
  módulo «Facturación» deja de ofrecerse en Configuración y su API da 404. Migración `V43`. Facturas completas,
  simplificadas y rectificativas, registros encadenados e inalterables, envío a la AEAT en segundo plano, PDF con
  código QR y declaración responsable. Para encenderla, `docs/verifactu.md`. Dependencia nueva: `com.google.zxing:core`.
- S49: cobro por asistencia a actos. Migración `V42` (`convocatoria_id` y alcance `ASISTENTES` en
  `cuota_extraordinaria`). Una cuota extraordinaria se emite a los presentes de una convocatoria celebrada, con filtro
  opcional por categorías; «Añadir los que faltan» tras corregir la lista, «Quién pagó en mano» para apuntar de una
  vez los cobros en efectivo o transferencia y atajo «Cobrar la asistencia» desde la convocatoria.
- S50: cuota de ingreso y plazos largos. Migración `V41` (duración máxima y cuota de ingreso en
  `cuota_configuracion`; frecuencia, marca de ingreso y forma de pago en `cuota_extraordinaria`). Las cuotas
  extraordinarias se pueden pagar en plazos mensuales, trimestrales, semestrales o anuales hasta la duración máxima de
  la entidad (12 meses, ampliable a 60). Cuota de ingreso opcional que se ofrece al dar de alta y se puede cobrar
  después desde la cuota del hermano o desde «Altas recientes sin cuota de ingreso», sin cobrarla dos veces
  (`409 ingreso_ya_cobrado`). «Mis recibos» abre el año en curso y separa los plazos futuros.

- Estabilización de los donativos (E10). Migración `V40` (código postal del donante cifrado y provincia aparte; los
  donantes anteriores se cifran al arrancar). Buscar hermanos y dar de alta un donante desde el censo exigen además
  `CENSO:VER`. Con solo `VER` en Donativos, la ficha del donante sale con el NIF enmascarado y sin domicilio, y los
  certificados (uno o el ZIP) exigen `EDITAR`. El ZIP limita antes de leer nada (2 por minuto y entidad) y lee las
  líneas en una sola consulta. Un donativo igual registrado en los 30 segundos siguientes da `409 donativo_duplicado`.
  Registrar o anular un donativo de un año con el 182 ya generado pide confirmar (`409 anio_declarado`) y queda en la
  auditoría. Un importe que no cabe en el 182 es un error de la revisión; un justificante usado para otro año se
  rechaza. Interfaz: errores junto a cada campo, foco al abrir y cerrar, plurales, confirmaciones con verbo, botón
  «Buscar» en donantes, motivo junto a «Generar fichero», enlaces de las incidencias a la ficha del donante y
  «Generar otra vez» en el historial del 182.

- S42: modelo 182 (cierra E10). Migración `V39` (contacto y teléfono del declarante en `donativos_configuracion` e
  historial `modelo182_generacion`). Pestaña «Modelo 182» en Donativos con revisión previa por año (errores y avisos),
  porcentaje de deducción y recurrencia calculados, y fichero de texto de la AEAT (ordinaria o sustitutiva) que solo
  se genera sin errores y con permiso de edición; queda en el historial con su huella.
- S41: donativos y certificados (abre E10). Migración `V38` (`donante`, `donativo`, `donativos_configuracion`, origen
  `DONATIVO` en el libro y categoría de sistema «Donativos»). Donantes hermanos o terceros con NIF obligatorio (NIF y
  domicilio cifrados), alta desde la ficha de un hermano, archivo y borrado sin donativos. Donativos en dinero (se
  apuntan solos en el libro, salvo «ya está en el libro») o en especie; se anulan con motivo y se rectifica el
  apunte. Certificado anual por donante en PDF o todos en ZIP, según el régimen de la entidad (Iglesia Católica, Ley
  49/2002 o justificante sin mención fiscal). Pantallas `/gestion/donativos` (registro, donantes y certificados).
  Marcada como confirmada la decisión de la estabilización de E9.

- Estabilización de la suscripción (E9). Migración `V37` (`suscripcion_impago.gracia_desde` y `cambio_manual`, índice
  por mes de las cuotas). El mes de una entidad que queda fuera de la remesa (sin mandato, mandato caducado, cuotas
  devueltas o desmarcada) queda pendiente para la siguiente en vez de perderse. La gracia del impago cuenta desde que se
  anota la devolución. Los cambios de estado manuales del SuperAdmin bloquean la fila y comparten cerrojo con la
  revisión de impagos, y el impago ya no los deshace al pagar. `activa_desde` es el día siguiente al fin real de la
  prueba. Tope explícito de 1.000 entidades (`409 demasiadas_entidades`). Planificación de la remesa con lecturas en
  bloque. Correos de impago con el nombre de la entidad y plurales. Interfaz: errores en cada campo, confirmaciones en
  la página con verbo (sin avisos del navegador), foco al abrir y cerrar, tablas desplazables con teclado, fechas en
  formato español, «terminada en 1234», tramos «Hasta N hermanos» y aviso de solo lectura en todas las pantallas
  (`/api/yo` lleva el estado de la entidad activa).

- S40: impago y suspensión de las entidades (cierra E9). Migración `V36` (días de gracia y de aviso en
  `suscripcion_configuracion`, `suscripcion_cuota.devuelta_el`, `suscripcion_impago`). Una cuota devuelta sin cobrar
  abre el impago y avisa por correo a los Administradores, con recordatorio cada N días; al acabar la gracia la
  entidad pasa sola a `SOLO_LECTURA` (una vez por impago) y, al cobrar o anular las cuotas, vuelve sola a `ACTIVA` si
  el bloqueo vino del impago. Panel «Impagos» en `/plataforma/cobros` (días de gracia y de aviso, entidades con
  impago, suspender). La entidad ve el aviso en Configuración → Suscripción. Revisión cada hora y al momento tras
  devolver, cargar o resolver una cuota. Los datos nunca se borran.

- S39: cobro mensual de Mananta a las entidades por remesa SEPA (E9). Migración `V35` (datos del acreedor en
  `suscripcion_configuracion`, `suscripcion_mandato`, `suscripcion_remesa`, `suscripcion_adeudo`, `suscripcion_cuota`).
  En `/plataforma/cobros` el SuperAdmin guarda los datos de Mananta como acreedor (IBAN cifrado), genera la remesa de
  un mes (vista previa con un cargo por entidad y las que no entran y por qué; se pueden desmarcar), descarga el
  pain.008 validado contra el XSD, la marca como cargada o la anula, marca devoluciones y resuelve las cuotas
  pendientes o devueltas (volver a cobrar, cobrada por transferencia, anular). En la ficha de cada entidad registra y
  cancela su mandato. Una cuota por entidad y mes, con el importe del plan al generarla (IVA incluido), sin prorrateo
  y desde el primer mes completo activa. La entidad ve su domiciliación y sus cuotas en Configuración
  (`GET /api/entidad/suscripcion/cobros`). `GeneradorPain008`, `SecuenciaAdeudo` y `MotivosDevolucion` pasan a
  `comun.sepa` para compartirlos con tesorería.
- S38: planes y periodo de prueba (E9). Migración `V34` (`plan`, `plan_tramo`, `suscripcion_configuracion`,
  `suscripcion_entidad`). El SuperAdmin crea planes con tramos por número de hermanos activos («hasta N hermanos →
  X € al mes», el último sin límite), elige el plan por defecto y los días de prueba de las altas nuevas
  (`/plataforma/planes`), cambia el plan de cada entidad desde su ficha y ve en `/plataforma/suscripciones` la cuota
  de hoy de todas y el total mensual. Las entidades en prueba pasan solas a `ACTIVA` el día siguiente al fin de la
  prueba (tarea cada hora, auditada) y se guarda desde cuándo están activas para el cobro (S39). En Configuración, la
  entidad ve su plan, sus tramos y su cuota (`GET /api/entidad/suscripcion`, `CONFIGURACION:VER`).
- Estabilización de las reservas (E8). Migración `V33` (`reserva.recibo_por_revisar` y `normas_sha256`). El límite
  de 5 pendientes y los de 50 espacios y 20 franjas aguantan peticiones simultáneas; no se aprueba una solicitud
  vencida, de un espacio archivado o de un hermano de baja (`409 reserva_no_aprobable`); las horas del cambio de
  hora y las ya pasadas dan `422`; borrar con una solicitud entrando da `409 en_uso`; un nombre con saltos de
  línea ya no bloquea las resoluciones; los avisos van al acceso vinculado hoy. «Recibo por revisar» se guarda,
  se filtra y se marca revisado (`POST /api/reservas/solicitudes/{id}/recibo-revisado`). Portal y gestión más
  claros y accesibles (comprobando/errores del día, errores por campo, confirmaciones con verbo, foco).
- S37: solicitud y aprobación de reservas (cierra E8). Migración `V32` (`reserva`, con restricción de exclusión
  `btree_gist` para que dos reservas aprobadas del mismo espacio nunca se solapen). El hermano pide un espacio desde
  su portal («Reservas»: fecha, franja, horas, uso, personas y normas), ve lo ocupado sin saber de quién y cancela
  sus pendientes; en gestión, «Solicitudes de reserva» para aprobar (con recibo de tipo `RESERVA` si tiene coste, o
  «sin coste»), rechazar con motivo o cancelar una aprobada (anula el recibo si aún no se cobró). Aviso por correo
  en cada paso y evento «ocupado» en el calendario. Secretaría pasa a `EDITAR` en Reservas. Un espacio o franja con
  reservas ya no se borra (`409 en_uso`). Errores nuevos `409 ocupado` y `409 gestionado_por_reserva`.
- S36: espacios y franjas (E8). Migración `V31` (`espacio`, `franja_espacio`). Con el módulo Reservas activado,
  la entidad da de alta sus espacios reservables (nombre, descripción, aforo, normas de uso en texto llano y
  antelación mínima y máxima para pedir), los archiva o los borra, y define sus franjas: día completo, medio día
  (de una hora a otra) o por horas dentro de una ventana con duración mínima y máxima, días de la semana y coste
  opcional (por hora en las de horas). Al crear un espacio se añade la franja «Día completo», gratis y todos los
  días. API bajo `/api/reservas/espacios` (`RESERVAS:VER`/`EDITAR`, `404` con el módulo apagado, `409
  limite_alcanzado` con 50 espacios o 20 franjas); pantallas «Espacios reservables» y detalle del espacio.
- Estabilización de la contabilidad (E7), sin migración. Un cobro o una remesa con fecha anterior a la apertura de
  su cuenta la adelanta, y los saldos, el cierre y los informes cuadran (una sola fórmula de saldos). Remesas y
  devoluciones que llegan con su ejercicio ya cerrado se apuntan hoy con la fecha real en el concepto (antes,
  `409` que bloqueaba la importación). El inicio de ejercicio no se puede cambiar si ya hay recibos o movimientos
  (`422`). La comparativa acota los años (antes, un bucle sin fin con valores extremos). Consultar no crea
  ejercicios. El fichero de una factura pagada no se sustituye (`409 factura_pagada_con_fichero`), la auditoría
  guarda las huellas y un fichero subido no queda huérfano si la operación se deshace; el pago no puede ser
  anterior a la factura y deshacerlo reactiva los avisos; el Excel de morosidad no corta el detalle (`422`).
  Interfaz: ayuda del importe propia, botones que explican qué falta, errores junto a la acción y foco al abrir
  cada bloque, confirmación al sustituir un fichero o archivar una cuenta, aviso en las descargas y tablas
  desplazables con teclado.
- S35: informes de tesorería (sin migración). Página «Informes» con cuatro pestañas: cuenta de ingresos y gastos
  por categoría y por meses con el ejercicio anterior al lado, estado de tesorería (saldos por cuenta, pendiente
  de cobro y de pago, posición neta), morosidad con antigüedad de la deuda (0–30, 31–90, 91–365 días y más de un
  año) y comparativa de hasta 5 ejercicios. Cada informe se descarga en Excel y PDF (marca «Provisional» si el
  ejercicio está abierto), y el libro en Excel con sus filtros (hasta 20.000 movimientos). Descargas limitadas a
  10 por minuto y auditadas. API bajo `/api/tesoreria/informes/**`, `/morosidad/pdf` y `/movimientos/excel`.
- S34: proveedores y facturas recibidas. Migración `V30` (`proveedor`, `factura_recibida`, `pago_factura`,
  `movimiento.pago_factura_id` con origen `FACTURA`, `cuota_configuracion.aviso_facturas_dias`). Proveedores con
  NIF, teléfono e IBAN cifrados; facturas con fichero, vencimiento y estado; pagar apunta exactamente un gasto en
  el libro (también con peticiones simultáneas) y deshacer el pago lo compensa con un apunte negativo. Tarjeta de
  vencimientos en Tesorería y correo diario a quien tiene Tesorería EDITAR. API bajo
  `/api/tesoreria/{proveedores,facturas}`; pantallas «Facturas de proveedores», ficha de factura y «Proveedores».
- S33: ingresos y gastos (libro de tesorería). Migración `V29` (`cuenta_tesoreria`, `categoria_movimiento`,
  `ejercicio_contable`, `saldo_ejercicio`, `movimiento` con *triggers* que impiden cambiar un ejercicio cerrado).
  Cuentas de caja y bancos («Caja» y «Banco» al empezar, IBAN cifrado y enmascarado, uso para los cobros, saldo
  de apertura), categorías con código PGC orientativo (tres de sistema para los cobros), movimientos manuales y
  traspasos editables mientras el ejercicio esté abierto, apuntes automáticos de cobros (uno por cobro), remesas
  cargadas (uno por remesa y categoría) y anulaciones o devoluciones (rectificación negativa con su fecha),
  saldos por cuenta y cierre de ejercicio en orden, con confirmación escrita y sin vuelta atrás. API bajo
  `/api/tesoreria/{cuentas,categorias-movimiento,movimientos,ejercicios}`; pantallas «Ingresos y gastos»,
  «Cuentas», «Categorías» y «Ejercicios». Registrar o anular cobros, cargar remesas y devoluciones con fecha en
  un ejercicio cerrado da `409 ejercicio_cerrado`.
- Estabilización de la tesorería (E6). Migración `V28` (`remesa.descargada`, `recibo.devuelto_desde`, claves
  ajenas de `remesa_adeudo` a hermano y mandato, índice `recibo (entidad_id, hermano_id)`, `ck_remesa_devueltos`
  sin exigir remesa cargada). Un cobro por domiciliación ya no se anula a mano (`409 cobro_domiciliado`); un
  recibo devuelto cobrado en ventanilla vuelve a `DEVUELTO` si se anula ese cobro. Anular una remesa
  descargada o con la fecha de cobro alcanzada exige `confirmado` (`409 remesa_descargada`). Nuevo `POST
  /api/tesoreria/remesas/{id}/rechazo` (el banco rechazó la remesa cargada entera); los rechazos de un pain.002
  se aplican también a remesas aún generadas y el rechazo total del fichero devuelve todos los cargos; aplicar
  sin devoluciones da `422 sin_devoluciones`. pain.002: importes sin exponente, fecha en Madrid y nunca antes
  del cobro, motivo del bloque solo si se rechazó. Gastos de devolución en el ejercicio de la entidad. Remesas:
  IBAN (mod-97) y nombre SEPA comprobados al planificar (`IBAN_INVALIDO`, `NOMBRE_INVALIDO`), caducidad del
  mandato a la fecha de cobro, sin valores del XSD en los logs. `409 recibos_con_movimientos` en lugar de 500
  al borrar recibos que pasaron por una remesa; extraordinarias con al menos un céntimo por plazo. Portal: el
  motivo bancario solo lo ve el pagador. SPA: «12.50» se lee como 12,50 € (antes 1.250 €), estados de carga y
  error con su propio texto en toda la aplicación, confirmaciones y errores junto a la acción.
- S32: portal «mis recibos». Sin migración. API `@SoloSesion` en `/api/portal/recibos` (listado por año con
  «solo pendientes», `/resumen`, `/{id}` y `/{id}/pdf`): cada hermano ve sus recibos y aquellos de los que es
  pagador según el recibo, sin anulados ni notas internas; otro id da `404`. PDF con el límite de 30/min y
  auditoría `recibo.pdf_portal`. En la SPA: «Mis recibos» con detalle y tarjeta de lo pendiente en el inicio.
- S31: devoluciones de adeudos SEPA. Migración `V27` (`devolucion_importacion` por huella; `remesa_adeudo` con la
  devolución y el recibo de gastos; `remesa.devueltos`/`importe_devuelto`; `recibo` admite el estado `DEVUELTO`
  y el tipo `GASTOS_DEVOLUCION`; `cuota_configuracion.gastos_devolucion`). API: `POST
  /api/tesoreria/devoluciones/analisis` y `POST /api/tesoreria/devoluciones` (fichero pain.002 `.001.03` o
  `.001.10`, `TESORERIA:EDITAR`), `GET /api/tesoreria/devoluciones` (historial, `VER`), `POST
  …/remesas/{id}/adeudos/{adeudoId}/devolucion` (marcado manual) y `POST /api/tesoreria/recibos/volver-a-remesar`.
  Un cargo se devuelve una sola vez y el mismo fichero no se aplica dos veces (`409 fichero_ya_importado`).
  Los recibos devueltos no vuelven solos a la remesa; se cobran en ventanilla, se anulan o se vuelven a
  remesar (con confirmación si el banco dijo que la cuenta o el mandato no sirven). En la SPA: «Tesorería →
  Devoluciones», marcado en el detalle de la remesa y «Volver a remesar» en Recibos.
- S30: remesas SEPA. Migración `V26` (`remesa`, `remesa_adeudo`, `remesa_recibo`, `remesa_contador`; `recibo`
  gana `remesa_id` y el estado `REMESADO`; `cobro` admite el medio `DOMICILIACION` ligado a una remesa;
  `cuota_configuracion.forma_envio_remesa`). API en `/api/tesoreria/remesas` (`TESORERIA:VER` para listar y ver;
  `TESORERIA:EDITAR` para la vista previa, generar, marcar como cargada, anular, cambiar la forma de envío por
  defecto y descargar el fichero o la relación, que llevan IBAN completos). Un cargo por pagador y mandato con
  todos sus recibos; FRST si el mandato no tiene cargos en remesas no anuladas y RCUR si no; fecha de cobro en
  día hábil TARGET con dos días hábiles de antelación. Fichero `pain.008.001.08` validado contra el XSD oficial
  (incluido en `resources/sepa/`) y guardado cifrado; envío manual con relación de cargos en Excel o PDF.
  Juego de caracteres SEPA conservador en `comun.sepa.CaracteresSepa`, pendiente de confirmar con el banco
  (D-4). Un recibo remesado no se cobra a mano ni se anula (`409 recibo_en_remesa`). En la SPA: «Tesorería →
  Remesas», nueva remesa en tres pasos y detalle con descargas, carga y anulación.
- S29: cobros manuales y estados de los recibos. Migración `V25` (tabla `cobro`; `recibo` gana
  `importe_cobrado`, anulación con motivo y `version`; estados `PENDIENTE`, `PARCIAL`, `COBRADO`, `ANULADO`
  con CHECK de coherencia). API en `/api/tesoreria` (`TESORERIA:VER` para ver un recibo, descargar el PDF y
  consultar la morosidad; `TESORERIA:EDITAR` para cobrar, cobrar a la vez los recibos de un mismo pagador,
  anular cobros y recibos con motivo y anular los pendientes de un hermano de baja). Cobros en efectivo o
  transferencia, también parciales y sin sobrepago; el estado lo calcula el servidor con bloqueo de fila y
  versión (dos cobros a la vez no duplican). Los cobros no se borran, se anulan. Un recibo con cobros (aunque
  estén anulados) ya no se puede deshacer, quitar ni retirar. `RecibosService.remesables()` deja fuera lo
  cobrado, cobrado en parte o anulado para la remesa de S30. Recibo en PDF (uno o varios, sin DNI ni IBAN) y
  pantalla de morosidad por pagador con Excel. En la SPA: detalle del recibo, «Cobrar los marcados», filtro
  por estado y «Tesorería → Morosidad».
- S28: cuotas extraordinarias. Migración `V24` (`cuota_extraordinaria`, sus tablas de categorías y hermanos, y
  `recibo` admite el tipo `EXTRAORDINARIA` con `cuota_extraordinaria_id`). API en
  `/api/tesoreria/extraordinarias` (`TESORERIA:VER` para listar y ver; `TESORERIA:EDITAR` para crear, editar,
  borrar el borrador, ver la vista previa, emitir, retirar la emisión y añadir o quitar hermanos). Una cuota
  lleva concepto, importe, fecha de cargo, de 1 a 12 plazos mensuales (céntimos sobrantes en el último) y se
  asigna a todos los hermanos de alta, a categorías o a hermanos concretos. Emitir crea un recibo por hermano
  y plazo en la misma tabla y numeración que los ordinarios, con su pagador y forma de pago prevista, y es
  idempotente (clave única por cuota, hermano y plazo; bloqueo por entidad). Añadir, quitar y retirar solo
  mientras los recibos sigan pendientes (`409 recibos_con_movimientos`). El listado de recibos filtra por tipo
  y por cuota. En la SPA, «Tesorería → Extraordinarias».
- S27: cuotas ordinarias y recibos. Migración `V23` (`cuota_configuracion`, `cuota_importe`,
  `cuota_fraccionamiento_hermano`, `recibo_generacion`, `recibo_contador` y `recibo`). API en
  `/api/tesoreria` (`TESORERIA:VER` para consultar cuotas, recibos y la cuota de un hermano;
  `TESORERIA:EDITAR` para configurar, generar, deshacer y cambiar el fraccionamiento de un hermano).
  La cuota es anual por categoría y ejercicio y se cobra de una vez o en 2, 4 o 12 plazos (por entidad y,
  si hace falta, por hermano; los céntimos sobrantes van en el último plazo). Generar «hasta un mes»
  crea los plazos que faltan y es idempotente (clave única por hermano, ejercicio y plazo; bloqueo por
  entidad). Prorrateo opcional en altas, número de recibo correlativo por ejercicio (`2026/000123`),
  pagador y forma de pago prevista en cada recibo, y deshacer la última generación mientras todo esté
  pendiente. En la SPA, «Tesorería» (Cuotas y Recibos) y la sección «Cuota y recibos» de la ficha.
- S26: envíos con enlace seguro. Migración `V22` (`envio`, `envio_elemento`, `envio_destinatario`,
  `envio_acceso` y `limite_ventana`). Gestión en `/api/secretaria/envios` (`SECRETARIA:VER` para el
  registro y el detalle; `SECRETARIA:EDITAR` para calcular el alcance, enviar, revocar y reenviar; los
  documentos exigen además `DOCUMENTOS:VER`). Un enlace personal por hermano activo con correo: token de
  256 bits, solo su SHA-256 en la base de datos, en el fragmento de la dirección del correo
  (`/enlace#token`). Página pública sin sesión en `POST /api/enlaces/consultar` y `/descargar`: un enlace
  inexistente, caducado, revocado, de un hermano de baja o de una entidad suspendida da siempre el mismo
  `404 enlace_no_disponible`. Límites en PostgreSQL: 30 peticiones por minuto e IP y 20 descargas por
  minuto y enlace (`429`). El acta se sirve con sus diligencias; el documento, en la versión enviada.
  Crear es idempotente por el id del envío. En la SPA, «Secretaría → Envíos» (registro, nuevo envío,
  detalle con accesos, revocar y reenviar), botón «Enviar por enlace» en actas y documentos y la página
  pública `/enlace` sin menú.
- S25: actas. Migración `V21` (`acta`, `acta_diligencia` y triggers de inmutabilidad). API en
  `/api/secretaria/actas` (`SECRETARIA:VER` para libro, pendientes, detalle, PDF y libro del año;
  `SECRETARIA:EDITAR` para redactar desde `POST /api/secretaria/convocatorias/{id}/acta`, guardar con
  control de versión, aprobar, añadir diligencias y borrar borradores). Un acta aprobada no cambia ni
  por API (`409 acta_aprobada`) ni por SQL (trigger); la convocatoria con acta no se reabre
  (`409 con_acta`). PDF con membrete, datos de la reunión, orden del día, texto con formato,
  asistentes y firmas según el tipo; el borrador lleva la marca «BORRADOR». Libro del año con índice.
  Límites: 20 PDF y 5 libros por minuto (`429`). En la SPA, «Secretaría → Actas» (libro y reuniones
  pendientes), editor con aviso de cambios sin guardar, aprobación con fecha, diligencias y descargas;
  enlace «Redactar el acta» / «Ver el acta» en la convocatoria celebrada.
- S24: convocatorias. Migración `V20` (`convocatoria`, `convocatoria_punto`, `convocatoria_destinatario`,
  `convocatoria_convocado`, `convocatoria_envio` y `evento.origen`/`origen_id`). Gestión en
  `/api/secretaria/convocatorias` (`SECRETARIA:VER` para ver lista, detalle, convocados y alcance;
  `SECRETARIA:EDITAR` para crear, cambiar, borrar borradores, convocar, reenviar, avisar de un cambio,
  añadir convocados, cancelar, marcar asistencia, quórum y cerrar o reabrir). Portal en
  `/api/portal/convocatorias` (mis convocatorias y confirmar asistencia) con `@SoloSesion`. Registro de
  envíos con huella del correo: reenviar no duplica. Al convocar aparece en el calendario (evento
  gestionado: `409 gestionado_por_convocatoria` si se toca desde allí); borrar un tipo de acto usado da
  `409 en_uso`. Envíos limitados a 10 por minuto (`429`). En la SPA, lista, editor con orden del día
  ordenable y confirmaciones de envío, pantalla de asistencia y quórum pensada para el móvil, página
  del portal y tarjeta «Próximas convocatorias» en el inicio.
- S23: documentos. Migración `V19` (`documento_carpeta`, `documento`, `documento_version`,
  `documento_destinatario`). Gestión en `/api/documentos` (`DOCUMENTOS:VER` para ver carpetas,
  documentos y descargar cualquier versión; `DOCUMENTOS:EDITAR` para carpetas, subir, cambiar, versiones,
  borrar y `alcance`). Portal en `/api/portal/documentos` (lista por carpeta o búsqueda, carpetas con algo
  visible, `recientes` y descarga de la vigente) con `@SoloSesion`. Visibilidad por documento (interno,
  solo cargos, todos, selección) evaluada en la consulta; cada descarga se audita y se limita a 60 por
  minuto (`429`). Errores nuevos `carpeta_no_vacia`, `max_versiones` y `version_vigente`; una parte
  multipart que falta da `400 peticion_invalida` en lugar de `500`. En la SPA, biblioteca con carpetas,
  migas y buscador, editor con versiones y confirmación de publicar, página del portal y tarjeta
  «Documentos recientes».
- S22: calendario. Migración `V18` (`evento`, con el tipo de acto por clave compuesta de la misma
  entidad). Gestión en `/api/calendario/eventos` (`CALENDARIO:VER` para ver un rango de hasta 100 días;
  `CALENDARIO:EDITAR` para crear, cambiar, cancelar, reactivar y borrar) y `/api/calendario/tipos-acto`.
  Portal en `/api/portal/calendario` (rango, detalle y `proximos`) con `@SoloSesion`: los eventos
  «solo cargos» solo los ve quien tiene algún perfil distinto de Hermano (se mira en cada consulta);
  lo demás da el mismo `404`. Fechas y horas de Madrid en la API, UTC en la base de datos; todo el día
  y varios días (hasta 31). Borrar un acto con eventos da `409 en_uso`. En la SPA, componente propio de
  mes, semana y lista (rejilla navegable con flechas; en el móvil, lista por defecto y marcas por día),
  con la vista y el día en la URL, y tarjeta «Próximos eventos» en el inicio del portal.
- S21: tablón de anuncios. Migración `V17` (`anuncio`, `anuncio_destinatario` y `anuncio_adjunto`, con
  claves compuestas para que perfiles, hermanos y ficheros sean de la misma entidad). Gestión en
  `/api/tablon/anuncios` (`TABLON:VER` para ver; `TABLON:EDITAR` para redactar, publicar con aviso
  opcional, retirar, borrar borradores y adjuntar hasta 5 ficheros de 10 MB) y destinatarios en
  `/api/tablon/destinatarios/perfiles` y `/hermanos`. Portal en `/api/portal/tablon` con `@SoloSesion`:
  cada persona ve los anuncios vigentes dirigidos a todos, a su ficha o a sus perfiles (resueltos al
  consultar); lo demás da el mismo `404`. Aviso por correo por el outbox, una sola vez por anuncio y un
  correo por dirección. El texto con formato se sanea con lista blanca (OWASP Java HTML Sanitizer
  20261110.1). Códigos nuevos `409 anuncio_publicado`, `estado_no_valido`, `max_adjuntos` y
  `422 caducado`. Variable nueva `MANANTA_URL_PUBLICA` (enlaces de los correos). Pantallas «Tablón de
  anuncios» en Gestión y en el portal, tarjeta «Últimos anuncios» en el inicio del portal y editor de
  texto con formato propio.
- S20: portal del hermano, inicio y mis datos. Migración `V16` (`solicitud_cambio_datos`, con teléfono
  y dirección cifrados y una sola pendiente por hermano). API `/api/portal/inicio`, `/mis-datos`,
  `/familia`, `/familia/{id}` y `/solicitud` (ver, pedir y anular) con `@SoloSesion`: la ficha sale de la
  membresía de la sesión y de otros solo se ven los dependientes activos, con datos reducidos. Gestión
  en `/api/censo/solicitudes` (`CENSO:VER` para ver; `CENSO:EDITAR` para aplicar o rechazar con motivo),
  con aviso por correo al hermano. Códigos nuevos `404 sin_ficha`, `409 solicitud_pendiente` y
  `solicitud_resuelta`. Pantallas «Mi portal», «Mis datos», familiar, «Pedir un cambio» y, en el censo,
  «Solicitudes de cambio de datos».
- S19: listados y búsqueda avanzada del censo. Sin migración. Filtros nuevos `antiguedadDesde`,
  `antiguedadHasta`, `edadDesde`, `edadHasta` (años, 0–120) y `acceso` (`CON_ACCESO`,
  `INVITACION_PENDIENTE`, `SIN_ACCESO`) en `/api/censo/hermanos` y `/api/censo/exportacion`; nuevos
  `/api/censo/recuento`, `/api/censo/listado` (PDF con 1–8 columnas y título) y `/api/censo/etiquetas`
  (A4 3 × 8 con posición inicial y «por familia»), todos con `CENSO:VER`. Hasta 5.000 hermanos y 10
  exportaciones por minuto; auditoría `censo.exportar` con formato, filtros y filas. Código nuevo
  `422 listado_vacio`. Dependencia Apache PDFBox 3.0.8. En el censo, «Más filtros» con los filtros en la
  URL y pantalla «Listados y etiquetas». El interceptor lee los errores de las descargas.
- S18: importación y exportación del censo. Sin migración. API `/api/censo/importacion/plantilla`
  (Excel con instrucciones y categorías), `/validacion` (sube un `.xlsx` o `.csv` de hasta 5 MB y 5.000
  filas y devuelve, sin guardar nada, qué filas se darían de alta, cuáles ya están en el censo y los
  errores por fila y columna) y `/api/censo/importacion` (mismo fichero y su huella: todo o nada, una
  importación a la vez por entidad) con `CENSO:EDITAR`; `/api/censo/exportacion` (Excel con los filtros
  de la lista e IBAN enmascarado, auditado) con `CENSO:VER`. Los hermanos que ya están (número, DNI o
  nombre y nacimiento) se omiten sin tocarlos. Revisión del ZIP antes de leer un Excel, 10 validaciones
  por minuto y persona. Códigos nuevos `400 fichero_no_valido`, `422 fichero_vacio`, `demasiadas_filas`,
  `importacion_con_errores` (con el informe), `409 fichero_distinto` e `importacion_en_curso`.
  Dependencias `fastexcel` y `fastexcel-reader` 0.20.4. Pantalla «Importar hermanos» y botón «Exportar a
  Excel» en el censo.
- S17: categorías de cuota, pagador y mandato SEPA. Migración `V15` (`categoria_cuota` con una por
  defecto por entidad y Adulto/Menor/Jubilado para las existentes; `hermano.categoria_cuota_id`
  obligatoria y `hermano.pagador_id`, ambas con clave foránea compuesta; `mandato_sepa` con referencia
  única por entidad y un solo mandato vigente por hermano). API `/api/censo/categorias` (alta, nombre,
  orden, activar, por defecto y borrado si no está en uso), `categoriaId` y `pagadorId` en la ficha,
  filtro `?categoria=` en el censo y `/api/censo/hermanos/{id}/mandatos` (registrar con referencia
  propuesta, corregir sin cobros, cancelar con motivo). El pagador se paga a sí mismo: sin cadenas ni
  ciclos, con bloqueo de las dos fichas. La baja de un pagador libera a sus dependientes y cancela su
  mandato; quitar la cuenta cancela el mandato. Avisos de cobro en la ficha. Códigos nuevos
  `409 referencia_duplicada` y `mandato_vigente_existe`. Pantallas «Categorías de cuota», sección
  «Cuota y pago» y «Mandato SEPA» en la ficha y aviso de dependientes en la baja.
- S16: altas, bajas y antigüedad. Migración `V14` (`hermano_periodo` con un solo periodo abierto por
  hermano y clave foránea compuesta con la ficha; `hermano.fecha_antiguedad` y `fecha_baja`;
  `entidad.regla_antiguedad`; el único de número pasa a aplazable para renumerar). API para dar de
  baja (retira el acceso y anula invitaciones), reingresar, añadir, corregir y borrar periodos;
  censo filtrado por estado y ordenado por número, apellidos o antigüedad; renumeración por antigüedad
  con vista previa y huella (`/api/censo/renumeracion`); regla de antigüedad en
  `/api/entidad/configuracion/antiguedad`. Códigos nuevos `409 ya_de_baja`, `ya_activo`,
  `reingreso_no_permitido` y `renumeracion_desactualizada`. Pantallas: sección «Altas, bajas y
  antigüedad» en la ficha, filtros del censo, «Renumerar por antigüedad» y regla en «Configuración».
- S15: ficha de hermano. Migración `V13` (`hermano` con DNI, IBAN, teléfono, dirección y código postal
  cifrados, huella HMAC del DNI, número y DNI únicos por entidad; `membresia.hermano_id` y
  `acceso_pendiente.hermano_id` con clave foránea compuesta para que la ficha sea siempre de la misma
  entidad; una ficha con un solo acceso vigente). API `/api/censo/hermanos` (listado de 50 por número
  con búsqueda por nombre sin tildes, número o DNI; ficha con el IBAN enmascarado y cada consulta
  auditada; alta con el siguiente número libre; edición que audita los campos cambiados sin sus
  valores) y `…/{id}/acceso` para invitar con el correo de la ficha, vincular con quien ya entra o
  desvincular (exige además `ACCESOS:EDITAR`). Al aceptar la invitación, la membresía queda vinculada a
  la ficha. Códigos nuevos `409 numero_duplicado`, `dni_duplicado` y `ficha_ya_vinculada`. Pantallas
  «Censo» y «Ficha de hermano» en Gestión, con validación de DNI/NIE e IBAN en el navegador.
- S14: aplicación de permisos. Anotaciones `@SoloSesion` y `@SinSesion` (con motivo) además de
  `@RequierePermiso` y `@SoloSuperAdmin`; la prueba de arquitectura rompe la build si un endpoint no
  declara exactamente una, y el interceptor responde `403 sin_permiso` (auditado) a cualquier ruta sin
  declaración. El logotipo de la entidad no declaraba permiso: ahora `@SoloSesion`. Prueba automática
  perfil × endpoint sobre todas las rutas. En el frontend, prueba de que toda pantalla tiene guarda y
  de que el menú coincide con ella; un `403` recarga los permisos antes de ir a «sin permiso». Sin
  migración.
- S13: usuarios de la entidad. Migración `V12` (estado `BLOQUEADA` en `membresia`, motivo y quién la
  cambió; el índice único cubre también las bloqueadas para que una invitación no salte el bloqueo).
  API `/api/entidad/usuarios` (listado con búsqueda y páginas de 50, cambiar perfiles, bloquear,
  desbloquear y retirar el acceso) y `/api/entidad/invitaciones` (invitar con varios perfiles,
  reenviar y anular), con `ACCESOS:VER` para consultar y `ACCESOS:EDITAR` para cambiar. Reglas: la
  entidad conserva siempre un Administrador (con bloqueo de filas frente a cambios simultáneos),
  nadie actúa sobre sí mismo y solo un Administrador da o quita ese perfil (`409
  ultimo_administrador`, `409 accion_sobre_si_mismo`, `403 solo_administrador`, `409
  ya_tiene_acceso`). Todo auditado. Pantalla «Usuarios» en Gestión con confirmación al bloquear y al
  retirar; un `403 solo_administrador` se muestra en la pantalla en lugar de llevar a «sin permiso».
- S12: perfiles y matriz de permisos. Migración `V11` (`permiso_perfil`, con la matriz inicial de los
  perfiles base para las entidades que ya existían). Once módulos en la matriz (Configuración, Accesos,
  Censo, Tablón, Calendario, Documentos, Secretaría, Tesorería, Reservas, Donativos y Facturación).
  Permisos efectivos = fijos del Administrador + el nivel más alto de la matriz entre los perfiles de la
  persona, recalculados en cada petición. API `/api/entidad/permisos` (ver con Accesos, cambiar con
  Accesos en edición; `422` si se intenta quitar un permiso fijo, `404` con perfiles de otra entidad) y
  `/api/entidad/perfiles-personalizados`. Pantalla «Permisos» (tabla en escritorio, tarjetas en móvil)
  con los perfiles personalizados; los módulos opcionales piden además `VER` para salir en el menú.
- S11: terminología, cargos y actos por tipo. Migración `V10` (`tipo_acto`, `entidad.nombre_sede` y
  nombres de perfil únicos por entidad). Cada entidad nueva recibe los cargos de su tipo y seis actos
  iniciales (Junta ordinaria, Junta extraordinaria, Asamblea general, Culto, Salida procesional y
  Convivencia); las que ya existían reciben los actos en la migración. API `/api/entidad/cargos` y
  `/api/entidad/actos` (ver con Configuración, cambiar con Configuración en edición): añadir,
  renombrar, ordenar y borrar, con `409 nombre_repetido` y `409 en_uso`. Nombre propio de la sede en
  la configuración y en `GET /api/yo`. Frontend: *pipe* `termino` con claves por tipo en `es.json`
  («cuartel» / «casa hermandad», «Presidencia» / «Cofrade Mayor»), pantalla «Cargos y actos» y script
  de CI que falla si una pantalla lleva esos términos escritos a mano.
- S10: configuración de la entidad. Migración `V9` (`entidad_modulo` y `entidad.email_respuesta`). API
  `/api/entidad/configuracion` para quien tiene Configuración (hoy, el Administrador): datos de
  contacto, correo de respuesta (`Reply-To` de los correos de la entidad), logotipo, colores, IBAN
  (solo se muestran sus 4 últimos caracteres), acreedor SEPA e inicio de ejercicio; tipo, nombre y CIF
  siguen siendo del SuperAdmin. Módulos opcionales Reservas, Donativos y Facturación: desactivados al
  crear la entidad; con el módulo apagado su API responde `404` y desaparece del menú.
  `@RequierePermiso` en marcha con los permisos fijos del Administrador. `GET /api/yo` devuelve
  colores, logotipo y módulos activos; el tema se aplica al entrar, al cambiar de entidad y al
  guardar. Pantalla «Configuración» con vista previa de colores. Todo cambio, auditado.
- Estabilización antes de S10 (recorrido real con auth-server): las invitaciones caducan a los 7 días,
  como su enlace en auth-server (antes 30: la pantalla mostraba «pendiente» con el enlace ya muerto);
  los mensajes de validación por defecto salen siempre en español (`ValidationMessages.properties`);
  `scripts/dev-comprobar.sh --backend` recorre además el alta de una cofradía, la invitación del
  Administrador, la creación de su cuenta, su entrada y la suspensión; `DESARROLLO.md` al día.
- S09: alta del Administrador e invitaciones. Migración `V8` (`acceso_pendiente` con outbox,
  `membresia_perfil`, motivos de bloqueo en `usuario` y eventos del webhook). El SuperAdmin invita
  al Administrador desde la ficha de la entidad (`/api/plataforma/entidades/{id}/invitaciones`:
  listar, invitar, reenviar y anular), con límite de 30 por hora. Mananta pide a auth-server
  `role=hermano` con `allowExisting` y reintenta ante 429/5xx. En el login, un correo verificado igual
  al de la invitación crea la membresía con sus perfiles. Webhook `/api/integracion/auth/eventos`
  firmado, idempotente y ordenado: bloqueo, desbloqueo, borrado de cuenta y cambio de correo. Errores
  nuevos `invitacion_duplicada`, `demasiadas_peticiones` y `servicio_no_disponible`. Variable nueva
  `MANANTA_AUTH_WEBHOOK_SECRET`.
- S08: alta y gestión de entidades por el SuperAdmin. Migración `V7` (datos de la entidad con IBAN
  cifrado, logotipo, colores, acreedor SEPA, inicio de ejercicio, fin de prueba y motivo de estado;
  tabla `perfil`). API `/api/plataforma/entidades` con `@SoloSuperAdmin` y regla de rutas: listado
  paginado con búsqueda, ficha, alta, edición, cambio de estado con motivo y logotipo. Al crear se
  generan los perfiles base y los cargos del tipo. Validación de NIF/CIF, IBAN, acreedor SEPA y
  contraste de colores (`comun.validacion`). `SOLO_LECTURA` rechaza toda escritura con
  `409 entidad_solo_lectura`. Pantallas `/plataforma/entidades` (listado, ficha y formulario).
- S06: auditoría, cifrado y errores. Tabla `auditoria` de solo inserción (V6) y `Auditor` con login,
  salida, cierre remoto, cambio de entidad, accesos sin permiso y cruzados, ficheros y correo, sin
  datos personales. Cifrado en columna AES-256-GCM con versiones de clave y re-cifrado al guardar
  (`CampoCifrado`) y huella HMAC para buscar por DNI (`HuellaBusqueda`); claves
  `MANANTA_CLAVES_CIFRADO`, `MANANTA_CLAVE_CIFRADO_ACTIVA` y `MANANTA_CLAVE_HUELLA`. Identificador de
  petición `X-Request-Id` en respuesta, logs y auditoría; logs JSON (ECS) en `prod` sin cabeceras ni
  cuerpos. Catálogo de códigos de error y esquema `Problema` en OpenAPI.
- S07: ficheros y correo. `ServicioFicheros` sobre S3 (SeaweedFS/AWS) con tabla `fichero`, límite de
  tamaño y lista cerrada de tipos por módulo comprobados por el contenido (un ejecutable renombrado a
  `.pdf` se rechaza), descarga como adjunto y URL firmadas de 5 min como mucho. `ServicioCorreo` con
  plantillas HTML y texto con la marca de la entidad, remitente «<Entidad> vía Mananta», cola
  `correo_saliente` con reintentos exponenciales, rechazo 5xx definitivo, purga a 90 días y tarea con
  ShedLock. Errores `413 fichero_demasiado_grande` y `422 tipo_fichero_no_permitido` (traducidos en
  el frontend). Correo de prueba en `dev`: `POST /api/dev/correo-prueba`.
- Especificación, arquitectura, ADR 0001–0006, backlog y fichas de S01–S11.
- S01: esqueleto del backend (Spring Boot 4.1.3, Java 25, PostgreSQL 18 con Flyway, OpenAPI en `dev`,
  errores `ProblemDetail` con código estable, reglas de arquitectura, Dockerfile y CI).
- S02: esqueleto del frontend (Angular 22, Material, i18n sin recompilar, layout adaptable y
  accesible, tema por entidad con contraste AA, interceptores CSRF y de errores, páginas de error;
  CI con lint, pruebas, build y e2e con axe).
- Cabecera: sin sesión ofrece «Iniciar sesión» y ya no muestra «Cambiar de entidad»; el selector y
  el nombre de usuario solo aparecen con sesión. Los botones de la barra usan el color de texto de la
  barra (contraste AA sobre el color de la entidad).
- S03: entorno de desarrollo con un comando (`scripts/dev.sh`): PostgreSQL 18, S3 (SeaweedFS),
  Mailpit y auth-server con la aplicación `MANANTA` sembrada; prueba de humo con login real en la CI;
  guía `docs/DESARROLLO.md`. MinIO se sustituye por SeaweedFS en la documentación.
- S05: núcleo multientidad. Tablas `entidad` y `membresia`; `EntidadScoped` con filtro de Hibernate
  activo en todas las consultas (también por clave) y verificación de `entidad_id` al insertar,
  cargar, actualizar y borrar; `ContextoEntidad` validado en cada petición; `GET /api/yo` con
  `entidades` y `entidadActiva`; `PUT /api/yo/entidad-activa` (rota la sesión); `403
  entidad_suspendida` y `409 sin_entidad_activa`; kit de pruebas de acceso cruzado y reglas ArchUnit.
  Frontend: pantalla «Elige tu entidad», selector en la barra (en móvil, en el menú de usuario).
- S04: login con auth-server mediante el BFF (código + PKCE, cliente confidencial). Sesión de 8 h en
  PostgreSQL (Spring Session JDBC) con cookie `MANANTA_SESION` `HttpOnly`/`Secure`/`SameSite=Lax` y
  rotación al entrar; CSRF con cookie `XSRF-TOKEN`; tabla `usuario` vinculada por `sub`;
  `GET /api/yo`, `POST /api/salir` (cierra también en auth-server) y receptor de Back-Channel Logout
  con control de `jti` repetido. En el frontend, menú de usuario con «Salir» (también en móvil).
