# Mananta web — Especificación funcional

Documento consolidado a partir de `MANANTA_WEB.docx` y de las respuestas de
[PREGUNTAS.md](PREGUNTAS.md) y [PREGUNTAS_2.md](PREGUNTAS_2.md). Es la referencia funcional; la
técnica está en [ARQUITECTURA.md](ARQUITECTURA.md).

## 1. Objetivo

Aplicación web para la gestión de **corporaciones bíblicas** (asociaciones cívico-culturales de
Puente Genil) y **cofradías**. Es **multientidad**: varias entidades conviven en la misma base de
datos y cada usuario solo ve las entidades a las que pertenece. Mananta cobra a cada entidad una
**mensualidad** por su uso.

## 2. Tipos de entidad

| | Corporación | Cofradía |
|---|---|---|
| Miembro | Hermano | Hermano |
| Sede (la entidad puede darle un nombre propio) | Cuartel | Casa hermandad |
| Perfil de presidencia | Presidencia | Cofrade Mayor |
| Cargos predefinidos (editables) | Vicepresidencia 1.ª, Vicepresidencia 2.ª, Ecónomo, Responsable de figuras, Mantenimiento del cuartel, Jefe de barra, Protocolo, Vocal | Vicecofrade, Prioste, Fiscal, Hermano Mayor, Teniente de Hermano Mayor, Mayordomía, Camarería, Vocal |
| Actos propios iniciales (editables; D-1 sigue abierta) | Junta ordinaria, Junta extraordinaria, Asamblea general, Culto, Salida procesional, Convivencia | Los mismos |

La terminología se resuelve siempre desde el tipo de la entidad; nunca se escribe «cuartel» o «casa
hermandad» fijo en una pantalla. Los textos viven en los ficheros de traducción con una clave por tipo
(`termino.sede.CORPORACION`) y se muestran con el *pipe* `termino`; un script de la CI
(`frontend/scripts/comprobar-terminos.mjs`) falla si una plantilla o una traducción genérica los lleva
escritos (S11). El Administrador crea, renombra, ordena y borra cargos y actos en «Cargos y actos»; un
cargo que alguien tiene o que está en una invitación pendiente no se puede borrar.

## 3. Perfiles y permisos

| Perfil | Quién lo asigna | Qué hace |
|---|---|---|
| **SuperAdmin** | Rol de Mananta en auth-server | Da de alta entidades y a su Administrador; gestiona planes, cobros, impagos y suspensiones. No ve datos internos de las entidades salvo lo necesario para soporte (auditado). |
| **Administrador** | SuperAdmin (el primero); después, otro Administrador | Configura la entidad, da acceso a hermanos, asigna perfiles y define la matriz de permisos. |
| **Presidencia / Cofrade Mayor** | Administrador | Lo que el Administrador le habilite en la matriz. |
| **Tesorería** | Administrador | Proceso contable completo (sección 7). |
| **Secretaría** | Administrador | Actas, convocatorias, documentos, tablón, calendario y envíos (sección 6). |
| **Hermano** | Por defecto a todo hermano con acceso | Portal del hermano (sección 5). |
| Cargos y perfiles personalizados | Administrador | Lo que el Administrador les habilite. |

- **Matriz de permisos por entidad:** perfil × módulo × `NINGUNO` / `VER` / `EDITAR`. Se aplica a todos
  los perfiles salvo SuperAdmin y Administrador, que tienen permisos fijos sobre la configuración.
- **Varios perfiles por persona:** los permisos se suman (gana el nivel más alto).
- **Módulos de la matriz:** Censo, Tablón, Calendario, Documentos, Secretaría (convocatorias y actas),
  Tesorería, Reservas, Donativos, Facturación.
- Una persona puede pertenecer a **varias entidades**, con perfiles distintos en cada una. Elige la
  entidad al entrar y puede cambiar sin volver a iniciar sesión.

## 4. Plataforma (SuperAdmin)

- **Alta de entidad:** tipo, nombre, CIF, dirección, logotipo, colores, IBAN, identificador de
  acreedor SEPA, inicio del ejercicio contable, plan, correo del Administrador.
- **Estados de entidad:** `PRUEBA` (periodo gratuito configurable, por defecto 30 días) → `ACTIVA` →
  `SOLO_LECTURA` (impago tras el periodo de gracia) → `SUSPENDIDA` (decisión del SuperAdmin: nadie de
  la entidad puede entrar). Los datos **nunca** se borran por impago.
- **Planes** (S38): por tramos de número de hermanos activos («hasta N hermanos → X € al mes», el último sin
  límite), configurables por el SuperAdmin. Cada entidad tiene un plan (el de por defecto al darla de alta) y ve en
  Configuración su plan, sus tramos y su cuota de hoy. Importes con IVA incluido. Días de prueba por defecto
  configurables (30); al día siguiente del fin de la prueba la entidad pasa sola a `ACTIVA`.
- **Cobro mensual** (S39): remesa SEPA (pain.008, CORE) generada por Mananta contra la cuenta de cada entidad, con
  el mandato SEPA que la entidad firma con Mananta (uno vigente; caduca a los 36 meses sin cobros). Una cuota por
  entidad y mes con el importe del plan al generarla, sin prorrateo y desde el primer mes completo en que está
  activa. Se cobra a entidades `ACTIVA` y `SOLO_LECTURA`. Si una de ellas queda fuera de la remesa de un mes (sin
  mandato, mandato caducado, cuotas devueltas o desmarcada), su cuota de ese mes queda pendiente y entra en la
  siguiente (E9). La remesa se marca como cargada o se anula; las
  devoluciones se marcan a mano y cada cuota devuelta se vuelve a cobrar, se da por cobrada por transferencia o se
  anula. La entidad ve en Configuración su domiciliación y sus últimas cuotas. Las facturas de Mananta se emiten
  fuera de la aplicación.
- **Impago** (S40): una cuota devuelta por el banco sin cobrar abre el impago, desde la primera devolución. Se avisa
  por correo a los Administradores (y en Configuración → Suscripción), con recordatorio cada N días (7 por defecto;
  0 los apaga). Tras el periodo de gracia configurable (30 días por defecto, contados desde que se anota la
  devolución) la entidad pasa sola a solo lectura, una vez por impago, y todas sus pantallas lo avisan. El SuperAdmin
  puede suspenderla desde el panel de impagos. Al cobrar o anular las cuotas, el impago se cierra y la entidad vuelve
  sola a `ACTIVA` si el bloqueo vino del impago; un cambio de estado manual posterior del SuperAdmin no se deshace.

## 5. Portal del hermano

- **Inicio** (S20): mis datos, mi familia (hermanos de los que soy pagador) y el estado de mi solicitud
  de cambio; anuncios, eventos, documentos, convocatorias y lo pendiente de pago (S21–S32).
- **Mis datos** (S20): consulta de la propia ficha, con DNI y cuenta enmascarados. El pagador ve de sus
  dependientes activos solo número, nombre, alta, antigüedad, categoría y fecha de nacimiento.
- **Solicitud de cambio de datos** (S20): el hermano propone cambios de correo, teléfono y dirección, y
  un comentario libre para lo demás (nombre, cuenta, datos de un familiar). Una pendiente a la vez;
  Secretaría la aplica o la rechaza con motivo y el hermano recibe un correo.
- **Mis recibos** (S32): los recibos propios y aquellos de los que es pagador (el pagador apuntado en el
  recibo al generarlo, aunque luego cambie), por año y con «solo pendientes»; estado en lenguaje llano,
  lo que queda por pagar, los pagos registrados (fecha, importe y medio, sin notas internas) y descarga en
  PDF. Los anulados no se muestran. En el inicio, el total pendiente. Se abre por el año en curso y
  los plazos que aún no tocan se cuentan aparte (S50).
- **Tablón de anuncios**: anuncios dirigidos a todos o a una selección (perfiles o cargos y hermanos
  concretos), con caducidad opcional, texto con formato básico y hasta 5 adjuntos (S21).
- **Documentos**: los publicados por Secretaría que le corresponden (para todos, solo cargos o una
  selección de perfiles y hermanos), por carpetas y con buscador; solo la versión vigente, y cada
  descarga queda registrada. Los recientes salen en el inicio (S23). Las actas, con S25.
- **Calendario**: eventos marcados por Secretaría que puede ver (visibilidad «todos» o «solo
  cargos»: quien tiene algún perfil distinto de Hermano) en vista de mes, semana o lista, y los
  próximos en el inicio (S22); las reservas aprobadas saldrán como «ocupado» (S37).
- **Reservas** (si la entidad las activa): solicitar la reserva de un espacio (cuartel, casa
  hermandad o espacios concretos).
- Siguiente versión: suscripción iCal al calendario y pago online de recibos (tarjeta o Bizum).

## 6. Secretaría

- **Convocatorias** de reuniones y asambleas: orden del día, destinatarios, envío por correo, registro
  de asistentes y quórum.
- **Actas** redactadas en la aplicación (editor de texto enriquecido), una por convocatoria celebrada;
  estados `BORRADOR` → `APROBADA` (inmutable tras aprobar, también en la base de datos) y exportación a
  PDF con el nombre y el logotipo de la entidad. Al aprobarla se numera (`n/año`, correlativo por año de
  la reunión) y se guarda el PDF definitivo con su huella. Los errores posteriores se corrigen con
  **diligencias** (notas al final, tampoco editables). Libro de actas del año en un PDF con índice (S25).
- **Documentos** de la entidad en carpetas (hasta 3 niveles), con versiones (hasta 20; la más reciente
  es la vigente) y visibilidad por documento: solo en Gestión (por defecto), solo cargos, todos o una
  selección. PDF, Word, Excel o imagen de hasta 20 MB (S23).
- **Envíos por correo** de actas aprobadas y documentos a hermanos seleccionados (S26), mediante
  **enlace seguro con caducidad** (30 días por defecto, de 1 a 90): un enlace personal por hermano activo
  con correo, sin adjuntos, que abre una página sin iniciar sesión. Registro de a quién se envió, cuándo y
  cada acceso o descarga; se puede revocar un enlace o el envío entero y reenviar a una persona. Un
  enlace caducado, revocado o inexistente se ve igual.
- **Tablón** y **calendario**: publica Secretaría y quien tenga permiso de edición en el módulo. Aviso
  por correo opcional al publicar un anuncio.

## 7. Tesorería

- **Cuotas ordinarias**: cuota **anual** por categoría (adulto, menor, jubilado, familia…) y ejercicio, que
  se cobra de una vez o **fraccionada** (semestral, trimestral o mensual): un fraccionamiento por defecto
  de la entidad y, si hace falta, uno propio por hermano. Generación de recibos mes a mes, sin duplicados.
- **Cuotas extraordinarias** (S28): concepto, importe único por hermano, fecha de cargo y uno o varios
  plazos (mensuales, trimestrales, semestrales o anuales) hasta la duración máxima de la entidad (12 meses al
  principio, ampliable a 60; S50), a todos los hermanos de alta, a categorías o a hermanos concretos. Se preparan como borrador y
  se **emiten** (un recibo por hermano y plazo, con la misma numeración que los ordinarios); después se
  puede añadir o quitar hermanos o retirar la emisión mientras los recibos sigan pendientes.
- **Cobro por asistencia a actos** (S49): una cuota extraordinaria puede cobrarse a los **presentes** de una
  convocatoria con la asistencia cerrada (por ejemplo, una comida), con un importe por asistente que pone
  Tesorería y, si se quiere, solo a algunas categorías (por ejemplo, los hermanos a prueba). Se cobra a los
  presentes con ficha y de alta; si la lista se corrige después, «Añadir los que faltan» emite solo los nuevos. Cómo
  paga cada uno se sabe en el acto: Tesorería marca quién pagó en mano y apunta el cobro de todos a la vez; el resto se
  domicilia si hay mandato o queda para ventanilla.
- **Cuota de ingreso** (S50): opcional. La entidad fija nombre, importe, frecuencia y plazos; se ofrece al dar de
  alta a un hermano y Tesorería puede cambiarla, no cobrarla o cobrarla después. Los plazos pendientes no se anulan
  solos en una baja, y en un reingreso no se cobra otra vez salvo que se marque a mano.
- **Pagador**: un hermano puede tener a otro como pagador. Se genera **un recibo por hermano**,
  agrupados en **un único cargo bancario por pagador**.
- **Remesas SEPA (pain.008)** con mandatos, secuencia FRST/RCUR y fecha de cobro (S30): un cargo por pagador,
  vista previa con lo que se queda fuera y por qué, y envío por **fichero SEPA** o **manual** (relación de
  cargos en Excel o PDF para darlos de alta en el banco). Se marca como cargada (recibos cobrados) o se anula
  (vuelven a pendientes). **Devoluciones** (S31): importación del fichero del banco (pain.002) o marcado a
  mano por cargo, con el motivo del banco; los recibos quedan «devueltos», con gastos opcionales en un recibo
  aparte, y se vuelven a remesar a mano, se cobran en ventanilla o se anulan. El mismo fichero no se aplica dos
  veces. Para no cobrar dos veces: un cargo del banco no se anula a mano (se marca devuelto), anular una remesa
  ya descargada pide confirmar que el banco no la cobró, y si el banco rechaza la remesa entera (antes o después
  de cargarla) todos sus cargos quedan devueltos.
- **Cobros manuales** (S29): efectivo y transferencia, también parciales y sin sobrepago. Estados del recibo:
  pendiente, cobrado en parte, cobrado y anulado, más remesado (S30) y devuelto (S31). Se pueden cobrar a la
  vez los recibos de un mismo pagador. Los cobros no se borran: se anulan con motivo, igual que un recibo (que
  solo se anula si no tiene cobros vigentes). Un recibo cobrado, cobrado en parte o anulado no entra en una
  remesa. Recibo en PDF y pantalla de **morosidad** por pagador (vencidos a una fecha, con antigüedad de la deuda) con exportación a Excel y PDF.
  Informes (S35): cuenta de ingresos y gastos por categoría y meses, estado de tesorería, comparativa de hasta 5
  ejercicios y libro en Excel.
- **Ingresos y gastos** (S33) por categorías (con código orientativo del Plan de Contabilidad de entidades sin
  fines lucrativos) y cuentas de caja y bancos, con traspasos entre cuentas, saldos y **cierre de ejercicio**
  irreversible (después nada con fecha en él cambia). Los cobros de recibos se apuntan solos: uno por cobro en
  ventanilla, uno por remesa y categoría al cargarla, y una rectificación negativa al anular o devolver un cobro.
  Diseño preparado para ampliarse a partida doble.
- **Facturas de proveedores** (S34): proveedores (NIF, teléfono e IBAN cifrados; se archivan, no se borran) y
  facturas recibidas con su fichero (PDF, JPEG o PNG hasta 10 MB, opcional y sustituible), vencimiento e importe
  total (sin desglose de IVA). Estados pendiente, pagada y anulada. Pagar es por el total y de una vez, y apunta
  un único gasto en el libro; deshacer un pago deja un apunte negativo y la factura vuelve a pendiente. Aviso de
  vencimientos en Tesorería y por correo diario a quien puede editar la tesorería: una vez al entrar en el plazo
  (7 días por defecto, configurable; 0 lo apaga) y otra al vencer.
- **Donativos** (activable por entidad; con solo permiso de consulta el NIF va enmascarado y los certificados exigen
  permiso de edición): registro con NIF del donante, certificado anual en PDF y
  fichero del **modelo 182**. S41: donantes hermanos (datos copiados de su ficha) o terceros, personas físicas o
  jurídicas; donativos en dinero (apunte automático en el libro, salvo que ya esté apuntado) o en especie
  (descripción, valoración y documento de entrega); anulación con motivo; certificado por año natural según el
  régimen de la entidad (Iglesia Católica, Ley 49/2002 o justificante sin mención fiscal si no está acogida).
  S42: revisión previa del modelo 182 por año natural (errores que impiden presentarlo y avisos), porcentaje de
  deducción y recurrencia calculados (80/40/45 % persona física, 40/50 % jurídica), fichero de texto de la AEAT
  (ordinaria o sustitutiva) con historial; persona de contacto y teléfono en la configuración del certificado.
- **Facturas emitidas a terceros** con **VeriFactu** (S43): construidas y **apagadas en toda la aplicación** hasta que el
  responsable decida usarlas; después se activan por entidad. Completas, simplificadas (hasta 400 €) y rectificativas
  por diferencias, con IVA o exentas del art. 20; no se editan ni se borran. Cada una se envía sola a la AEAT y su PDF
  lleva el código QR. Obligatorio para quien facture con un programa desde el 6-10-2028 (RDL 43/2026).

## 8. Censo de hermanos

- La ficha existe **sin usuario**; el acceso a la aplicación es opcional y se vincula a una ficha.
- Datos: número de hermano, nombre y apellidos, DNI, fecha de nacimiento, fechas de alta y baja,
  contacto (correo, teléfono, dirección), IBAN con mandato SEPA (referencia y fecha de firma),
  categoría de cuota, pagador. Categorías por entidad (Adulto, Menor y Jubilado al empezar; una por
  defecto). El pagador es otro hermano de alta que se paga a sí mismo (sin cadenas ni ciclos); su baja
  libera a quienes dependían de él. Mandato SEPA CORE con referencia única por entidad, uno vigente por
  hermano, que se cancela al quitar la cuenta o dar de baja y avisa a los 36 meses sin cobros (S17).
- **Historial de altas y bajas** y **antigüedad**; listados ordenados por antigüedad. Cada alta o
  reingreso abre un periodo y cada baja lo cierra con fecha y motivo (voluntaria, impago,
  fallecimiento, expulsión u otro; tras fallecimiento no hay reingreso). La baja retira el acceso a la
  aplicación. La antigüedad sigue la regla de la entidad: solo el periodo actual (por defecto), suma de
  periodos o desde la primera alta. Renumeración opcional por antigüedad con vista previa (S16).
- **Importación** desde Excel o CSV con plantilla descargable, validación previa con informe de errores
  por fila y columna y alta de todo o nada; los hermanos que ya están (número, DNI o nombre y fecha de
  nacimiento) se omiten sin modificarlos. **Exportación** a Excel con los filtros del censo, el IBAN
  enmascarado y auditada (S18).
- **Búsqueda avanzada y listados** (S19): filtros por estado, categoría, antigüedad, edad y acceso a la
  aplicación, que se guardan en la dirección de la página. Con ellos se saca el Excel, un listado en PDF
  con las columnas elegidas (hasta 8, nunca la cuenta) o etiquetas para sobres (A4 de 3 × 8, 70 × 37
  mm, desde cualquier posición y, si se quiere, una por familia). Hasta 5.000 hermanos por vez; cada
  salida queda auditada con quién la hizo, el formato y los filtros.

## 9. Reservas

- La entidad define uno o varios **espacios reservables** y sus **franjas** (día completo, medio día,
  horas). Cada espacio tiene aforo opcional, normas de uso y antelación mínima y máxima para pedir (2 y 180
  días por defecto); cada franja, días de la semana y coste opcional (por hora en las de horas). Al crear un
  espacio se añade la franja «Día completo», gratis. Hasta 50 espacios y 20 franjas por espacio (S36).
- El hermano solicita desde su portal (fecha, franja y, en las de horas, hora de inicio y número de horas;
  uso, personas y aceptación de las normas), dentro de la antelación del espacio y con como mucho 5
  solicitudes pendientes (las de fecha ya pasada no cuentan). Ve lo ya ocupado ese día, sin saber de quién, y
  cancela sus pendientes. Se guarda la huella de las normas que aceptó. Las horas que no existen o se repiten por
  el cambio de hora no se pueden pedir, ni una hora de hoy que ya pasó.
- Aprueba Secretaría (que tiene `EDITAR` en Reservas desde S37) o quien tenga permiso de edición en Reservas.
  Dos reservas aprobadas del mismo espacio nunca se solapan (también con peticiones simultáneas); las
  pendientes sí pueden coincidir y la que choca con una aprobada se rechaza con motivo. Tampoco se aprueba una
  solicitud con la fecha pasada, de un espacio archivado o de un hermano de baja (se rechaza con motivo).
- **Coste opcional**: al aprobar, se genera un recibo de tipo «Reserva» en Tesorería (salvo que se apruebe
  «sin coste»); sus cobros van a la categoría «Reservas de espacios» del libro. Una reserva aprobada la cancela
  la entidad con motivo: sale del calendario y su recibo se anula si aún no tiene cobros. Si ya los tenía o estaba
  en una remesa, la reserva queda marcada «recibo por revisar» hasta que alguien de Reservas la marca revisada.
- Aviso por correo al aprobar, rechazar o cancelar, a quien tenga hoy el acceso vinculado a la ficha. Las reservas aprobadas aparecen en el calendario como
  «ocupado», sin mostrar quién reserva. Un espacio o franja con reservas ya no se borra: se archiva.

## 10. Requisitos transversales

- **RGPD:** auditoría de accesos y cambios; DNI, IBAN y datos de contacto cifrados; exportación y
  supresión de los datos personales de un hermano; retención definida (S44, `docs/legal/politica-retencion.md`).
  - Exportación en JSON desde la ficha (CENSO:EDITAR) y desde el portal (solo lo propio), 10 por hora.
  - Supresión solo de hermanos de baja sin acceso, recibos abiertos ni reservas pendientes; exige además
    CONFIGURACION:EDITAR y teclear el número. Lo contable queda bloqueado 6 años desde el 31-12 de la última
    operación y después se anonimiza solo («Hermano suprimido»).
  - El XML y los IBAN de las remesas se purgan a los 14 meses del cobro.
  - Registro de actividades de tratamiento en PDF (Configuración) y cláusula informativa en el portal.
- **Correo:** buzón común de Mananta con el nombre de la entidad como remitente.
- **Idioma:** español, con textos en ficheros de traducción.
- **Dispositivos:** web adaptable al móvil, instalable como PWA.
- **Despliegue:** VPS con Docker Compose; preparado para AWS (ECR, ECS, S3, RDS, balanceador, WAF).

## 11. Decisiones pendientes

| Id | Pregunta | Bloquea |
|---|---|---|
| D-1 | Lista de **actos propios** de cada tipo de entidad (por ejemplo, Semana Santa, Cuaresma, cultos…), para el calendario y las convocatorias. | S11 (se puede empezar con una lista vacía editable) |
| D-2 | Formato del fichero de **devoluciones** que da el banco (pain.002, camt.054 o Norma 19 de devoluciones). Mientras tanto, S31 lee pain.002 `.001.03` y `.001.10`, y se pueden marcar a mano. Pedir al banco un fichero de ejemplo. | Primer uso real de S31 |
| D-3 | **Dominio** de producción. | S45 |
| D-4 | **Caracteres** que admite el banco en la referencia del mandato y en los textos de la remesa, versión del mensaje (`pain.008.001.08` o `.02`) y antelación para subir el fichero. Mientras tanto, juego conservador SEPA (S30). | Primer uso real de S30 |
