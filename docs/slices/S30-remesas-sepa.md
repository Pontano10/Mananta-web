# S30 · Remesas SEPA (pain.008)

**Épica:** E6 · **Depende de:** S29 (y S17 mandatos, S10 datos de la entidad) · **Estado:** hecho

## Objetivo
Que Tesorería genere, con unos pocos clics, el **fichero de adeudos SEPA (pain.008)** de los recibos
domiciliados pendientes, listo para subirlo a la banca electrónica: **un cargo por pagador y mandato**,
secuencia **FRST/RCUR** correcta, fecha de cobro válida, XML **validado contra el XSD oficial** y con el
total que cuadra al céntimo con los recibos. Después marca la remesa como cargada (los recibos pasan a
cobrados) o la anula si el banco la rechazó. Si la entidad prefiere no usar el fichero, puede elegir el
**envío manual**: la misma remesa, pero en lugar del XML se obtiene una relación de cargos para
teclearlos uno a uno en la banca electrónica.

## Leer antes
ESPECIFICACION §7 (remesas, pagador) y §8 (mandato) · ARQUITECTURA §9 (remesa SEPA) · ficha S17
(`MandatosService`: referencia, 36 meses, huella del IBAN) · ficha S27 (`recibo`, bloqueo por entidad
`NumeradorRecibos`) · ficha S29 (`RecibosService.remesables()`, estados) · S10 (IBAN y
`acreedor_sepa_id` de la entidad) · ADR-0006 (cifrado en columna).

**Normas (vigentes a 2026-12):**
- EPC **SDD Core Rulebook 2025 v1.0** (en vigor desde el 5-10-2025) y sus *Implementation Guidelines*
  cliente-banco (EPC130-08): mensaje **pain.008.001.08** (ISO 20022, versión 2019).
- AEB, *Órdenes en formato ISO 20022 para emisión de adeudos directos SEPA – esquema básico*
  (versión octubre 2025), guía que siguen los bancos españoles.
- Juego de caracteres SEPA (EPC217-08): latín básico `a-z A-Z 0-9 / - ? : ( ) . , ' + espacio`.

## Alcance
- Incluye:
  - **Nueva remesa** (`/gestion/tesoreria/remesas/nueva`), en tres pasos en la misma pantalla:
    1. **Fecha de cobro** (por defecto el primer día hábil TARGET a partir de hoy + 5 días naturales;
       mínimo hoy + 2 días hábiles TARGET; máximo hoy + 1 año) y **«recibos hasta»** (por defecto el
       último día del mes de la fecha de cobro: entran los recibos cuyo periodo o fecha de cargo
       empiece en esa fecha o antes).
    2. **Vista previa:** adeudos agrupados por pagador con sus recibos, importe, secuencia (FRST/RCUR),
       referencia del mandato e IBAN **enmascarado**; totales (número de adeudos, recibos e importe).
       Debajo, **recibos que no entran y por qué** (pagador sin IBAN, sin mandato vigente, mandato
       caducado por 36 meses sin cobros, cuenta cambiada desde la firma del mandato). Se pueden
       desmarcar pagadores enteros (no recibos sueltos: un adeudo = todos los recibos del pagador).
    3. **Generar:** crea la remesa y descarga el resultado según la **forma de envío** elegida.
  - **Forma de envío** (se elige en el paso 1; por defecto, la de la configuración de Tesorería de la
    entidad, que a su vez empieza en «Fichero SEPA»):
    - **Fichero SEPA:** se genera el XML pain.008 descrito abajo para subirlo a la banca electrónica.
    - **Envío manual al banco:** no se genera XML. Se obtiene una **relación de cargos** en Excel y en
      PDF (A4), una fila por adeudo: titular (pagador), IBAN completo, importe, referencia y fecha de
      firma del mandato, secuencia FRST/RCUR, concepto y recibos incluidos, con el total al pie. Sirve
      para dar de alta los cargos a mano en la web del banco o entregarla en la oficina. Los mismos
      requisitos de mandato e IBAN, los mismos estados (generada → cargada / anulada) y la misma
      agrupación por pagador.
    - En ambos casos la remesa guarda la forma de envío; el resultado se guarda cifrado (lleva IBAN
      completos) y se puede volver a descargar idéntico.
  - **Configuración:** en la pantalla de remesas, «Forma de envío por defecto» (`FICHERO_SEPA` / `MANUAL`),
    con `TESORERIA:EDITAR`. Solo cambia lo que se propone; cada remesa puede elegir.
  - **Agrupación:** un adeudo (`DrctDbtTxInf`) por pagador y mandato, con la suma de sus recibos
    (los del pagador y los de sus dependientes). Concepto (`Ustrd`, ≤ 140): «Cuotas <entidad>» + los
    números de recibo que quepan («2026/000123, 2026/000124 y 3 más»).
  - **Secuencia:** `FRST` si el mandato no tiene ningún adeudo en una remesa no anulada; si no, `RCUR`.
    Un bloque `PmtInf` por secuencia (como pide el XSD). Sin `OOFF` ni `FNAL` (las cuotas son
    recurrentes; al cancelar el mandato no se envía «final»).
  - **XML pain.008.001.08**, esquema `CORE`, `ChrgBr = SLEV`, `BtchBookg = true`, acreedor con nombre
    de la entidad, IBAN de la entidad e identificador de acreedor (`CdtrSchmeId`); deudor con nombre
    del titular (el pagador), IBAN, mandato y fecha de firma; agente del deudor sin BIC
    (`<Othr><Id>NOTPROVIDED</Id></Othr>`, IBAN-only); sin direcciones (no hacen falta para cuentas del
    EEE). `MsgId`, `PmtInfId` y `EndToEndId` únicos y en el juego reducido. `NbOfTxs` y `CtrlSum` en
    cabecera y en cada bloque. **Se valida contra el XSD oficial** antes de guardarlo: si no valida,
    no se crea la remesa (`500` interno con registro técnico, nunca un fichero inválido).
  - **Juego de caracteres conservador y ajustable** (pendiente de confirmar con el banco, ver «Punto
    pendiente»): una sola clase `comun.sepa.CaracteresSepa` con:
    - **Textos** (nombres, concepto): latín básico SEPA. Se transliteran tildes y diéresis (á→a, ü→u),
      `ñ→n`, `ç→c`, `º ª €` se quitan, `&→Y` y cualquier otro carácter pasa a espacio; espacios
      repetidos se juntan y se recorta a la longitud del campo (nombre 70, concepto 140).
    - **Identificadores** (referencia de mandato, `MsgId`, `PmtInfId`, `EndToEndId`): `A-Z 0-9 / - ? : ( )
      . , ' +`, sin espacios, sin empezar ni acabar en `/` y sin `//`, ≤ 35. El patrón que ya usa
      `MandatosService` (S17) se mueve a esta clase para que ambos lo compartan.
    - Si el banco admite más (por ejemplo `Ñ` y `Ç`, que la AEB permite), basta con cambiar la clase
      y sus pruebas, sin migración.
  - **Comprobación previa de datos de la entidad:** IBAN de la entidad, nombre e identificador de
    acreedor con formato español (`ES` + 2 dígitos de control ISO 7064 mod 97-10 + sufijo de 3 + NIF)
    → si falta o es inválido, `422 datos_acreedor_incompletos` con enlace a Configuración.
  - **Estado de recibo `REMESADO`** (nuevo): al generar, los recibos incluidos pasan a `REMESADO` con
    `remesa_id`. Un recibo remesado no se puede cobrar a mano ni anular (`409 recibo_en_remesa`) y no
    aparece en `remesables()`; deshacer generación de S27 y retirar/quitar de S28 lo cuentan como
    movimiento.
  - **Estados de la remesa:** `GENERADA` → `CARGADA` o `ANULADA`.
    - **Marcar como cargada** (desde la fecha de cobro; confirmación): crea un cobro de medio
      `DOMICILIACION` por recibo (fecha = fecha de cobro, importe = pendiente), los recibos pasan a
      `COBRADO` y se anota `fecha_ultimo_cobro` en cada mandato (con lo que el siguiente adeudo sale
      `RCUR`). S31 partirá de aquí para las devoluciones.
    - **Anular** (solo `GENERADA`, motivo obligatorio ≤ 300; para cuando el banco rechaza el fichero o
      no se llega a enviar): los recibos vuelven a `PENDIENTE` sin `remesa_id`; los mandatos que iban
      como `FRST` siguen siéndolo.
  - **Listado de remesas** (`/gestion/tesoreria/remesas`): referencia `REM-2026-0001` (correlativa por
    entidad y año de generación), fecha de cobro, adeudos, importe, estado; paginado, más recientes
    primero. **Detalle** con los adeudos (IBAN enmascarado) y sus recibos, y acciones.
  - **Descargar el XML** otra vez (el mismo fichero, byte a byte): se guarda **cifrado** (AES-GCM,
    ADR-0006) porque contiene IBAN completos. Cada descarga se audita y se limita a 20/min por persona.
  - **Idempotencia y concurrencia:** generar toma el bloqueo por entidad, relee los recibos con
    `FOR UPDATE` y exige que todos sigan remesables y que el total coincida con la vista previa
    (`409 recibos_cambiados` si algo cambió: se vuelve a la vista previa). Pulsar dos veces no crea dos
    remesas. Máximo 5.000 adeudos por remesa (`422 remesa_demasiado_grande`).
  - Auditoría: `remesa.generar`, `remesa.descargar`, `remesa.cargar`, `remesa.anular` (referencia,
    número de adeudos e importe; nunca IBAN ni nombres).
  - Textos en `es.json`; códigos nuevos en `CODIGOS_CONOCIDOS` de `error-api.ts`.
- No incluye:
  - Devoluciones e importación del fichero del banco (S31, D-2), gastos de devolución, reintento.
  - Remesas B2B, adeudos de un solo pago (`OOFF`) o con modificación de mandato (`AmdmntInd`).
  - Envío directo al banco (EBICS, API): el fichero se sube a mano a la banca electrónica.
  - Apuntes en el libro de ingresos (S33).
  - Remesa de Mananta a las entidades (S39, reutilizará el generador).

## Diseño
**Migración `V26__remesas_sepa.sql`:**
- `remesa (id, entidad_id, anio, numero, referencia, fecha_cobro DATE, hasta DATE, estado
  GENERADA/CARGADA/ANULADA, adeudos INTEGER, recibos INTEGER, total NUMERIC(12,2), msg_id VARCHAR(35),
  forma_envio FICHERO_SEPA/MANUAL, xml_cifrado BYTEA, xml_huella VARCHAR(64) (nulos en manual), motivo_anulacion, creado/creado_por, cargada/cargada_por,
  anulada/anulada_por, version)`; únicos `(entidad_id, anio, numero)` y `(entidad_id, msg_id)`;
  índice `(entidad_id, creado DESC)`.
- `remesa_adeudo (id, entidad_id, remesa_id, pagador_id, mandato_id, secuencia FRST/RCUR,
  end_to_end_id, importe)`; único `(remesa_id, pagador_id)`.
- `recibo`: `remesa_id UUID NULL` con FK compuesta `(entidad_id, remesa_id)`, `remesa_adeudo_id`;
  `ck_recibo_estado` añade `REMESADO`; índice parcial por `remesa_id`. Cobro: medio `DOMICILIACION`
  añadido al `CHECK` del medio.
- Contador `remesa_contador (entidad_id, anio, ultimo)`.
- Configuración: `cuota_configuracion.forma_envio_remesa VARCHAR(15) NOT NULL DEFAULT 'FICHERO_SEPA'` (la
  configuración de Tesorería ya vive ahí, S27).

**Backend** (`tesoreria`, paquete `remesas`; usa `MandatosService` y `HermanosService` por su API,
nunca sus tablas):
- `GeneradorPain008` (puro, sin BD: datos → XML; reutilizable en S39), `ValidadorXsd` (XSD
  `pain.008.001.08.xsd` en `resources/sepa/`), `CaracteresSepa`, `CalendarioTarget` (fines de semana,
  1 ene, Viernes Santo, Lunes de Pascua, 1 may, 25 y 26 dic).
- `MandatosService.vigenteParaCobro(hermanoId)` devuelve referencia, fecha de firma, si ya tuvo
  adeudos y si la cuenta cambió; `HermanosService.ibanParaRemesa(...)` descifra el IBAN solo dentro del
  generador. `MandatosService.anotarCobro(mandatoId, fecha)` al cargar.

**API** (todo `TESORERIA`):

| Método y ruta | Permiso | Errores |
|---|---|---|
| `POST /api/tesoreria/remesas/vista-previa` `{fechaCobro, hasta}` | EDITAR | 422 `fecha_cobro_invalida`, `datos_acreedor_incompletos`, `sin_recibos_remesables` |
| `POST /api/tesoreria/remesas` `{fechaCobro, hasta, formaEnvio, pagadoresExcluidos[], totalEsperado}` | EDITAR | 409 `recibos_cambiados`; 422 los anteriores y `remesa_demasiado_grande` |
| `GET /api/tesoreria/remesas?pagina` · `GET …/{id}` | VER | 404 |
| `GET /api/tesoreria/remesas/{id}/xml` | **EDITAR** (lleva IBAN completos) | 404, 409 `remesa_manual`, 429 |
| `GET /api/tesoreria/remesas/{id}/relacion?formato=xlsx\|pdf` | **EDITAR** (lleva IBAN completos) | 404, 429 |
| `GET /api/tesoreria/remesas/configuracion` | VER | — |
| `PUT /api/tesoreria/remesas/configuracion` `{formaEnvio}` | EDITAR | 422 |
| `POST …/{id}/carga` | EDITAR | 409 `remesa_no_generada`, 422 `antes_de_fecha_cobro` |
| `POST …/{id}/anulacion` `{motivo}` | EDITAR | 409 `remesa_no_generada`, 422 |

Cobros y anulación de S29 añaden `409 recibo_en_remesa`.

**Frontend:** entrada «Remesas» en Tesorería; listado, nueva (pasos con estados de carga/vacío/error y
aviso claro de lo excluido) y detalle; botón «Descargar fichero» con nombre
`remesa-REM-2026-0001.xml`; confirmación al cargar y al anular. En el listado de recibos, filtro y
etiqueta «En remesa» con enlace a la remesa.

## Pruebas obligatorias
- **XSD:** el XML generado (FRST y RCUR juntos, nombres con tildes, `ñ`, `&` y signos raros) valida
  contra `pain.008.001.08.xsd`; un XML manipulado no valida.
- **Importes:** `CtrlSum` y `NbOfTxs` de cabecera y bloques = suma de recibos al céntimo (casos con
  céntimos sobrantes de S27); el total de la remesa = suma de sus recibos.
- **Agrupación:** pagador con dos dependientes → un adeudo con tres recibos; pagadores excluidos no
  entran.
- **Secuencia:** mandato nuevo → FRST; tras cargar → RCUR; tras anular una remesa → sigue FRST.
- **Exclusiones:** sin IBAN, sin mandato, mandato caducado, cuenta cambiada, recibo parcial, cobrado,
  anulado, ventanilla.
- **Caracteres:** transliteración y recorte; identificadores rechazan espacios, `//` y `/` final.
- **Fechas:** días hábiles TARGET (Viernes Santo y Lunes de Pascua de varios años); fecha mínima.
- **Estados:** cobrar o anular un recibo remesado → 409; cargar crea cobros `DOMICILIACION` y deja
  `COBRADO`; anular devuelve a `PENDIENTE`; dos generaciones simultáneas → una remesa y un 409.
- **Envío manual:** no genera XML (`409 remesa_manual`); la relación (Excel y PDF) tiene una fila por
  adeudo y el mismo total; la forma por defecto sale de la configuración y se puede cambiar por remesa.
- **Descarga:** mismo fichero byte a byte; en BD no aparece ningún IBAN en claro.
- **Autorización:** VER no genera, no carga, no anula ni descarga el XML; sin TESORERIA → 403
  (matriz automática de S14).
- **Acceso cruzado:** usuario de A no ve, descarga, carga ni anula remesas de B ni adivinando IDs, y no
  puede meter recibos ni pagadores de B en la suya.
- **Migración** con Testcontainers (PostgreSQL 18). Frontend: specs de los tres pasos y del detalle;
  e2e del flujo vista previa → generar → cargar.

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** permisos por endpoint; la descarga del XML exige EDITAR.
- **Manipulación:** el navegador solo manda fechas, exclusiones y el total esperado; los importes y la
  agrupación los calcula el servidor; recibos bloqueados con `FOR UPDATE`.
- **Repudio:** auditoría de generar, descargar, cargar y anular.
- **Divulgación:** XML cifrado en BD; IBAN enmascarado en pantallas y vista previa; sin IBAN ni nombres
  en logs ni en la auditoría; acceso cruzado probado.
- **Denegación de servicio:** 5.000 adeudos por remesa, 20 descargas/min.
- **Integridad financiera:** nunca un fichero que no valide; total que cuadra; un recibo no puede
  estar en dos remesas vivas (estado + `FOR UPDATE`).

## Punto pendiente (confirmar con el banco antes del primer uso real)
- **Caracteres admitidos** en la referencia del mandato y en los textos (¿`Ñ`, `Ç`, minúsculas,
  espacios?). Hasta entonces se usa el juego conservador descrito arriba, que todo banco SEPA acepta.
- **Versión del mensaje** (`pain.008.001.08`; algún banco puede seguir pidiendo `.001.02`) y
  **antelación** con la que hay que subir el fichero (aquí, 2 días hábiles como mínimo).
- Recomendación: generar una remesa de prueba pequeña y subirla en modo validación/prueba del banco.

## Hecho cuando
- El XML valida contra el XSD oficial `pain.008.001.08` y su total cuadra al céntimo con los recibos.
- En envío manual, la relación de cargos (Excel y PDF) cuadra con los recibos y sigue el mismo ciclo.
- Un pagador con varios dependientes recibe un único cargo; FRST/RCUR sale del historial del mandato.
- Un recibo remesado no se puede cobrar a mano ni meter en otra remesa; cargar y anular dejan los
  estados correctos.
- Autorización y acceso cruzado probados; IBAN nunca en claro fuera del fichero.
