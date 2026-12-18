# S34 · Proveedores y facturas recibidas

**Épica:** E7 · **Depende de:** S33 (libro, cuentas, categorías, ejercicios), S07 (ficheros y correo) ·
**Estado:** hecho

## Objetivo
Que Tesorería registre los **proveedores** y las **facturas que recibe** (con su PDF), vea qué vence y qué
está pagado, y que **al pagar una factura se apunte solo el gasto en el libro**, una vez y en la cuenta
elegida. Quien lleve la tesorería recibe un **aviso de los vencimientos** para no dejar facturas sin pagar.

## Leer antes
ESPECIFICACION §7 («Facturas de proveedores») · ARQUITECTURA §9 («Libro» y «Ejercicio») · S33 (`movimiento`,
`LibroService`, `EjerciciosContablesService.exigirAbierto`, rectificaciones negativas, *trigger* de ejercicio
cerrado) · S07/S23 (`ServicioFicheros`, `DetectorTipo`, límite de descargas) · S21 (aviso por correo con
*outbox*) · S10 (cifrado de IBAN y enmascarado).

## Alcance
- Incluye:
  - **Proveedores** (`/gestion/tesoreria/proveedores`): nombre o razón social (≤120, obligatorio), NIF/CIF
    opcional (validado, **cifrado** con huella para que no se repita en la entidad), correo, teléfono,
    IBAN opcional (cifrado, siempre enmascarado), **categoría de gasto por defecto** opcional y nota (≤500).
    Lista con buscador y número de facturas pendientes. Un proveedor con facturas no se borra: se
    **archiva** (no aparece al dar de alta facturas, pero sus facturas siguen ahí).
  - **Facturas recibidas** (`/gestion/tesoreria/facturas`):
    - Datos: proveedor, **número de la factura** del proveedor (≤40; no se repite para el mismo proveedor),
      fecha de emisión, **fecha de vencimiento** (por defecto la de emisión; no anterior a ella), concepto
      (≤200), categoría de gasto (por defecto la del proveedor), **importe total** (> 0, `NUMERIC(12,2)`)
      y nota opcional.
    - **Fichero de la factura**: PDF, JPEG o PNG de hasta 10 MB, comprobado por su contenido (no por la
      extensión). Es opcional al dar de alta (a veces llega después) y se puede **sustituir** mientras la
      factura no esté anulada; el anterior se borra del almacén.
    - **Estados:** `PENDIENTE` → `PAGADA`, o `ANULADA` (con motivo, solo si está pendiente). En pantalla se
      marca además **«vencida»** (pendiente con vencimiento pasado) y **«vence pronto»**.
    - Una factura pendiente se **edita**; pagada o anulada, solo se cambian la nota y el fichero.
  - **Pagar una factura** (botón en el detalle): fecha de pago (por defecto hoy), cuenta de tesorería
    (por defecto la «para transferencias y remesas») y nota. En la misma transacción se registra el pago y
    se crea **un gasto en el libro** (origen `FACTURA`) con la categoría de la factura, concepto
    «Factura {número} · {proveedor}» y enlace a la factura. El pago es **por el total y de una vez**.
  - **Deshacer un pago** (error al marcarla pagada): con motivo. Como en S33, el gasto original no se
    toca: se crea una **rectificación negativa** con fecha de hoy y la factura vuelve a `PENDIENTE` (se puede
    volver a pagar). Si el ejercicio del pago está cerrado, la rectificación va al ejercicio abierto.
  - **Libro:** el detalle de un gasto de origen `FACTURA` enlaza a la factura y a su PDF (es el justificante
    que S33 dejó para este *slice*); no se edita ni borra a mano (409 `movimiento_automatico`).
  - **Lista de facturas:** filtros estado (por defecto «pendientes»), proveedor, «vencidas», «vencen en
    los próximos 7 días», fechas de vencimiento y texto; totales pendiente y vencido; paginada de 50 en 50;
    ordenada por vencimiento. En la ficha del proveedor, sus facturas.
  - **Aviso de vencimientos:**
    - En la aplicación: tarjeta en la página de Tesorería con cuántas facturas están vencidas y cuántas
      vencen en los próximos días, con enlace a la lista ya filtrada.
    - Por correo: una tarea diaria (8:00, hora de Madrid) envía **un solo correo resumen por entidad** a
      cada usuario con **Tesorería EDITAR**, solo si hay facturas que avisar. Cada factura se avisa **una vez
      cuando entra en el plazo** («vence en N días») y **otra al vencer** sin pagar; no se repite cada día.
      El plazo N se configura en Tesorería (por defecto **7 días**; 0 apaga el correo).
  - Menú de Tesorería: «Facturas» y «Proveedores». Textos en `es.json`.
- No incluye:
  - Desglose de IVA, retenciones de IRPF ni modelo 347 (se guarda el total; se puede ampliar más adelante).
  - Pagos parciales o fraccionados de una factura.
  - Pago de facturas por remesa SEPA de transferencias (pain.001) ni conexión con el banco.
  - Lectura automática de la factura (OCR) o buzón de correo de facturas.
  - Facturas emitidas por la entidad (VeriFactu, fase posterior) e informes (S35).
  - Gastos sin factura: siguen siendo movimientos manuales del libro (S33).

## Diseño

### Migración `V30__proveedores_y_facturas.sql`
- `proveedor (id, entidad_id, nombre VARCHAR(120), nif_cifrado, nif_huella, correo, telefono_cifrado,
  iban_cifrado, iban_final, categoria_id NULL, nota, archivado, version)`; único `(entidad_id, nif_huella)`
  cuando no es nulo; índice `(entidad_id, lower(nombre))`; FK compuesta `(entidad_id, categoria_id)` →
  `categoria_movimiento`.
- `factura_recibida (id, entidad_id, proveedor_id, numero VARCHAR(40), fecha_emision, fecha_vencimiento,
  concepto, categoria_id, importe NUMERIC(12,2), nota, fichero_id NULL, estado PENDIENTE|PAGADA|ANULADA,
  motivo_anulacion, aviso_plazo TIMESTAMPTZ NULL, aviso_vencida TIMESTAMPTZ NULL, creado, creado_por,
  version)`; único `(entidad_id, proveedor_id, lower(numero))`; `CHECK` importe > 0, vencimiento ≥ emisión,
  motivo solo si anulada; índice `(entidad_id, estado, fecha_vencimiento)`.
- `pago_factura (id, entidad_id, factura_id, fecha, cuenta_id, nota, estado VIGENTE|DESHECHO, motivo,
  deshecho, deshecho_por, creado, creado_por)`; único parcial `(entidad_id, factura_id) WHERE estado =
  'VIGENTE'` (nunca dos pagos vivos de la misma factura, ni con peticiones simultáneas).
- `movimiento`: columna `pago_factura_id NULL`, origen nuevo `FACTURA` (`tipo = GASTO`, importe > 0) y
  rectificación de pago (`RECTIFICACION` con `tipo = GASTO`, importe < 0, `pago_factura_id` y
  `rectifica_id`). Se sustituyen los `CHECK` de origen con `DROP/ADD CONSTRAINT` (sin editar V29). Únicos
  parciales `(entidad_id, pago_factura_id)` para `FACTURA` y para su `RECTIFICACION`: **exactamente un gasto
  por pago** y una rectificación como mucho.
- `configuracion_tesoreria` o columna en la configuración existente: `aviso_facturas_dias INT DEFAULT 7`
  (0–60).

### Dominio (`tesoreria`)
- `ProveedoresService`, `FacturasRecibidasService` (alta, edición, anulación, fichero, pagar, deshacer
  pago). Pagar y deshacer bloquean la factura (`FOR UPDATE`), comprueban el ejercicio con
  `exigirAbierto(fecha)` y llaman a `LibroService.apuntarPagoFactura(pago)` /
  `rectificarPagoFactura(pago, hoy)` en la misma transacción.
- Fichero a través de `ServicioFicheros` (módulo `TESORERIA`, nunca `Almacen` directo); tipos permitidos por
  `DetectorTipo`.
- `AvisoVencimientosFacturas`: `@Scheduled` diario con `@SchedulerLock`, por entidad con
  `ContextoEntidad.ejecutarPara` antes de abrir la transacción (lección de S26); marca `aviso_plazo` /
  `aviso_vencida` y encola el correo en el *outbox* en la misma transacción (idempotente si se relanza).
- Todo con `entidad_id` y el filtro común (ADR-0003).

### API (todo `@RequierePermiso(TESORERIA, …)`)
| Método y ruta | Nivel | Errores |
|---|---|---|
| `GET /api/tesoreria/proveedores?q&archivados&pagina` · `GET /{id}` | VER | 404 |
| `POST /api/tesoreria/proveedores` · `PUT /{id}` · `POST /{id}/archivo` | EDITAR | 404, 409 `nif_repetido`, 409 `conflicto_version`, 422 |
| `GET /api/tesoreria/facturas?estado&proveedor&vencidas&proximas&desde&hasta&q&pagina` | VER | 400 |
| `GET /api/tesoreria/facturas/{id}` · `GET /{id}/fichero` (60/min) | VER | 404, 429 |
| `POST /api/tesoreria/facturas` (multipart: datos + fichero opcional) · `PUT /{id}` | EDITAR | 404, 409 `factura_repetida`, 409 `factura_no_pendiente`, 409 `proveedor_archivado`, 409 `conflicto_version`, 413, 415 `tipo_no_permitido`, 422 |
| `PUT /api/tesoreria/facturas/{id}/fichero` | EDITAR | 404, 409 `factura_anulada`, 413, 415 |
| `POST /api/tesoreria/facturas/{id}/anulacion` (`{motivo}`) | EDITAR | 404, 409 `factura_no_pendiente`, 422 |
| `POST /api/tesoreria/facturas/{id}/pago` (`{fecha, cuentaId, nota}`) | EDITAR | 404, 409 `factura_no_pendiente`, 409 `ejercicio_cerrado`, 422 (cuenta archivada o de otra entidad, fecha futura) |
| `POST /api/tesoreria/facturas/{id}/pago/deshacer` (`{motivo}`) | EDITAR | 404, 409 `factura_no_pagada`, 422 |
| `GET /api/tesoreria/facturas/resumen-vencimientos` | VER | — |
| `GET/PUT /api/tesoreria/configuracion-facturas` (`{avisoDias}`) | VER / EDITAR | 422 |

Auditoría: alta/edición/archivo de proveedor, alta/edición/anulación de factura, cambio de fichero, pago,
deshacer pago y descarga del fichero. Códigos nuevos en `CODIGOS_CONOCIDOS` de `error-api.ts`.

### Frontend
- `facturas`: lista (tabla en escritorio, tarjetas en móvil) con chips «Vencida»/«Vence pronto», totales y
  filtros en la URL; formulario con selector de proveedor (con alta rápida), subida del fichero y
  categoría por defecto; detalle con visor/descarga del PDF, «Pagar», «Deshacer pago» y «Anular» con
  confirmación; enlace al gasto del libro.
- `proveedores`: lista con buscador, ficha con sus facturas, archivar con confirmación.
- Tarjeta de vencimientos en la página de Tesorería; campo «Avisar N días antes» en la configuración.
- Estados vacío/carga/error con `mn-estado-contenido`; WCAG 2.2 AA; importe con coma o punto.

## Pruebas obligatorias
- **Autorización:** VER lee y no escribe; sin permiso 403; `PermisosPorEndpointIT` cubre los nuevos.
- **Acceso cruzado:** usuario de A no lee, edita, paga, anula ni descarga el fichero de una factura de B, ni
  ve sus proveedores, ni con el id de B (404); una factura de A no usa un proveedor, una categoría ni una
  cuenta de B; el pago no se apunta en una cuenta de B.
- **Exactamente un movimiento:** pagar crea un gasto con el importe y la categoría de la factura; pagar dos
  veces (también **dos peticiones simultáneas**) deja un solo pago y un solo gasto (409 la segunda);
  deshacer crea una rectificación negativa y la factura vuelve a pendiente; volver a pagar crea un gasto
  nuevo; el saldo de la cuenta cuadra al céntimo.
- **Ejercicio cerrado:** pagar con fecha en un ejercicio cerrado → 409; deshacer un pago de un ejercicio
  cerrado apunta la rectificación en el abierto; el *trigger* de S33 sigue protegiendo los gastos de factura.
- **Validaciones:** número repetido para el mismo proveedor (409; con otro proveedor sí se admite),
  vencimiento anterior a la emisión, importe ≤ 0 o con más de 2 decimales, categoría de ingreso, NIF mal
  formado o repetido, proveedor archivado, fichero de otro tipo disfrazado con extensión `.pdf` (415) y de
  más de 10 MB (413).
- **Aviso:** con N = 7 avisa una vez de la que entra en plazo y otra al vencer; no repite al relanzar la
  tarea; no avisa de pagadas ni anuladas; solo a usuarios con Tesorería EDITAR de esa entidad; N = 0 no
  envía correo.
- **Migración** en PostgreSQL 18 (Testcontainers) y `ArchUnit`.
- Frontend: specs de servicio y componentes (lista, formulario, pago); e2e del alta de una factura con PDF y
  su pago, con axe.

## Amenazas (STRIDE breve)
- **Tampering:** pagar dos veces o editar el importe de una factura pagada para descuadrar → índice único de
  pago vigente, bloqueo de fila, factura pagada no editable, gasto automático no editable.
- **Repudio:** auditoría de pagos, anulaciones, cambios de fichero y descargas, con usuario y motivo.
- **Elevation / acceso cruzado:** entidad de la sesión; proveedor, categoría, cuenta y fichero validados
  dentro de la entidad (FK compuestas `(entidad_id, id)`); el fichero solo se sirve a través de la factura.
- **Info disclosure:** NIF, teléfono e IBAN del proveedor cifrados (un autónomo es persona física) e IBAN
  enmascarado; el correo de aviso solo lleva número, proveedor, importe y vencimiento, sin adjuntos.
- **Spoofing de fichero:** tipo por contenido, tamaño máximo, nombre saneado, descarga con
  `Content-Disposition: attachment`.
- **DoS:** listas paginadas, subida limitada a 10 MB, descargas 60/min.

## Decisiones que confirmar con Víctor
1. **Solo el importe total**, sin desglose de IVA ni retenciones (las entidades no suelen deducir el IVA; se
   puede añadir más adelante).
2. **Pago de una vez por el total** (sin pagos parciales); deshacer un pago deja una rectificación negativa
   y la factura vuelve a pendiente.
3. **Aviso por correo** diario a quien tenga Tesorería EDITAR: una vez al entrar en plazo (7 días por
   defecto, configurable) y otra al vencer; además, la tarjeta en la aplicación.
4. **Fichero opcional** al dar de alta (PDF, JPEG o PNG, ≤10 MB), sustituible; sin historial de versiones.
5. **NIF, teléfono e IBAN del proveedor cifrados**; el NIF no se repite dentro de la entidad.

## Cambios al implementar
- Ficheros: se usan los códigos que ya tenía `ServicioFicheros`: `413 fichero_demasiado_grande` y
  `422 tipo_fichero_no_permitido` (no `415`).
- Proveedor archivado o de otra entidad al registrar una factura: `422 proveedor_no_valido` (como
  `cuenta_no_valida`), en lugar de `409 proveedor_archivado`. Una factura ya registrada conserva su proveedor
  aunque se archive.
- La configuración del aviso va en `GET/PUT /api/tesoreria/facturas/configuracion` y se edita al pie de la lista
  de facturas. Con 0 días no hay correo y la marca «vence pronto» usa 7.
- El NIF se valida como NIF, NIE o CIF español; un proveedor extranjero se registra sin NIF (anotarlo en la nota).
- Alta rápida desde la factura: solo el nombre; el resto se completa en «Proveedores».
- La tarjeta de vencimientos está en la página de recibos (portada de Tesorería) y en la lista de facturas.
- Cambiar el vencimiento de una factura pendiente borra sus marcas de aviso, para que se vuelva a avisar.

## Hecho cuando
- Una factura pagada genera exactamente un movimiento, también con peticiones simultáneas; deshacer el
  pago lo compensa sin tocar el original.
- Los vencimientos se ven en la aplicación y se avisan por correo sin repetirse.
- Autorización y acceso cruzado probados; migración probada; CI verde.
