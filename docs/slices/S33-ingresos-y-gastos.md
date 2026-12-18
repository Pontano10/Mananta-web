# S33 · Ingresos y gastos

**Épica:** E7 · **Depende de:** S29 (cobros), S30–S31 (remesas y devoluciones), S10 (inicio del ejercicio) ·
**Estado:** hecho

## Objetivo
Que Tesorería lleve el **libro de ingresos y gastos** de la entidad: cuentas (caja y bancos), categorías,
movimientos a mano, **apuntes automáticos de los cobros de recibos**, saldos por cuenta y **cierre de
ejercicio** que deja el año inmutable. El diseño queda preparado para pasar a partida doble (Plan de
Contabilidad de entidades sin fines lucrativos) sin rehacer el libro.

## Leer antes
ESPECIFICACION §7 (ingresos y gastos) · ARQUITECTURA §9 («Libro» y «Ejercicio») · S10 (`inicioEjercicio`) ·
S27 (`CalendarioCuotas.ejercicioDe`, etiqueta `2026` o `2026/2027`) · S29 (`cobro`, `CobrosService`,
anular cobro) · S30 (remesa `CARGADA`, cobros `DOMICILIACION`) · S31 y E6 (devoluciones y rechazos que anulan
cobros `DOMICILIACION`).

## Alcance
- Incluye:
  - **Cuentas de tesorería** (`/gestion/tesoreria/cuentas`): tipo `CAJA` o `BANCO`, nombre, IBAN opcional
    (cifrado, siempre enmascarado), activa/archivada. Al entrar por primera vez se crean **«Caja»** y
    **«Banco»** (esta con el IBAN de la entidad, si lo tiene). Una cuenta con movimientos no se borra: se
    archiva. Una cuenta se marca **«para cobros en efectivo»** y otra **«para transferencias y remesas»**
    (por defecto Caja y Banco).
  - **Categorías** de ingreso y de gasto (`/gestion/tesoreria/categorias`), con nombre, tipo y **código
    de cuenta del PGC de ESFL** opcional (solo informativo, para la futura partida doble). Iniciales:
    - Ingresos: Cuotas ordinarias (720), Cuotas extraordinarias (720), Gastos de devolución repercutidos
      (759), Donativos (723), Subvenciones (740), Loterías, rifas y actos (705), Otros ingresos (759).
    - Gastos: Cultos y actos (629), Flores y cera (602), Mantenimiento de la sede (622), Suministros (628),
      Seguros (625), Comisiones bancarias (626), Material y oficina (629), Otros gastos (629).
    Se pueden renombrar, añadir y archivar; las tres primeras de ingresos son **de sistema** (las usan los
    apuntes automáticos): se renombran pero no se archivan.
  - **Movimientos manuales**: ingreso o gasto con fecha, cuenta, categoría, concepto (≤200), importe
    (> 0, `NUMERIC(12,2)`) y nota opcional (≤500). **Traspaso** entre dos cuentas (p. ej. ingresar la caja
    en el banco): no cuenta como ingreso ni gasto, solo mueve saldo. Mientras el ejercicio esté abierto se
    pueden **editar y borrar** (auditado); con el ejercicio cerrado, no.
  - **Apuntes automáticos de cobros** (en la misma transacción que el cobro, idempotentes):
    - Cobro en efectivo → ingreso en la cuenta «efectivo»; transferencia → cuenta «transferencias».
    - Remesa marcada como **cargada** → **un ingreso por remesa y categoría** (ordinarias, extraordinarias)
      en la cuenta «remesas», con fecha de cobro de la remesa (el banco abona una sola partida).
    - Categoría según el tipo de recibo: ordinaria, extraordinaria o gastos de devolución.
    - **Anular un cobro o devolver un cargo** no toca el apunte original: genera un **apunte de
      rectificación** con importe negativo en la misma cuenta y categoría, con la fecha de la anulación o
      devolución. Así un ejercicio cerrado nunca cambia y el saldo del banco cuadra con el extracto.
    - Los apuntes automáticos no se editan ni se borran a mano; enlazan al recibo o la remesa de origen.
  - **Libro** (`/gestion/tesoreria/libro`): filtros ejercicio (por defecto el actual), cuenta, tipo,
    categoría, origen (manual/automático), fechas y texto; totales de ingresos, gastos y resultado del
    filtro; paginado de 50 en 50; ordenado por fecha.
  - **Saldos** (cabecera de cuentas y del libro): por cuenta, saldo inicial del ejercicio + ingresos −
    gastos ± traspasos, a la fecha de hoy y a fin de ejercicio. El **saldo inicial del primer ejercicio** se
    teclea por cuenta (mientras el ejercicio esté abierto); los siguientes salen del cierre.
  - **Cierre de ejercicio** (`/gestion/tesoreria/ejercicios`): lista de ejercicios con estado, resultado y
    saldos. Se cierra solo un ejercicio **ya terminado** y **en orden** (no se cierra 2026 con 2025 abierto),
    tras una pantalla de resumen y confirmación escrita. Al cerrar se guardan los saldos finales por cuenta,
    que pasan a ser los iniciales del siguiente. **El cierre no se deshace** desde la aplicación.
    - Con el ejercicio cerrado se rechaza (409 `ejercicio_cerrado`): crear, editar o borrar movimientos con
      fecha en él, cambiar sus saldos iniciales y **registrar o anular cobros con fecha en él** (la anulación
      de un cobro antiguo se registra con fecha de hoy, en el ejercicio abierto).
    - Además, la base de datos lo impide por su cuenta: un *trigger* rechaza `INSERT/UPDATE/DELETE` de
      movimientos de un ejercicio cerrado.
  - Menú de Tesorería: «Libro», «Cuentas», «Categorías» y «Ejercicios». Textos en `es.json`.
- No incluye:
  - Justificantes adjuntos a un movimiento (los PDF de facturas llegan con S34).
  - Partida doble real (asientos, apuntes en debe/haber, plan de cuentas completo): solo se deja preparado.
  - Conciliación bancaria e importación de extractos (Norma 43).
  - Informes, comparativa entre ejercicios y exportación a Excel/PDF (S35).
  - Presupuesto por categorías.
  - Traspaso de los cobros anteriores a S33: aún no hay datos reales; los apuntes empiezan con S33.

## Diseño

### Migración `V29__ingresos_y_gastos.sql`
- `cuenta_tesoreria (id, entidad_id, tipo CAJA|BANCO, nombre VARCHAR(80), iban_cifrado, iban_ultimos4,
  uso_efectivo BOOL, uso_banco BOOL, archivada, codigo_pgc VARCHAR(10), version)`; único `(entidad_id,
  lower(nombre))`; índices parciales únicos para que solo haya una cuenta de efectivo y una de banco por
  entidad.
- `categoria_movimiento (id, entidad_id, tipo INGRESO|GASTO, nombre VARCHAR(80), codigo_pgc VARCHAR(10),
  sistema VARCHAR(30) NULL, archivada, orden)`; único `(entidad_id, sistema)` cuando no es nulo.
- `ejercicio_contable (entidad_id, ejercicio INT, inicio DATE, fin DATE, estado ABIERTO|CERRADO, cerrado
  TIMESTAMPTZ, cerrado_por, resultado NUMERIC(12,2))`; PK `(entidad_id, ejercicio)`. Se crea al primer
  movimiento o consulta; `inicio/fin` se fijan entonces con el inicio de ejercicio de la entidad (si luego
  se cambia en Configuración, solo afecta a ejercicios aún no creados).
- `saldo_ejercicio (entidad_id, ejercicio, cuenta_id, saldo_inicial, saldo_final NULL)`.
- `movimiento (id, entidad_id, ejercicio, fecha, tipo INGRESO|GASTO|TRASPASO, cuenta_id, cuenta_destino_id
  NULL, categoria_id NULL, importe NUMERIC(12,2), concepto, nota, origen MANUAL|COBRO|REMESA|RECTIFICACION,
  cobro_id NULL, remesa_id NULL, rectifica_id NULL, creado, creado_por, version)`.
  - `CHECK`: traspaso con destino distinto y sin categoría; ingreso/gasto con categoría y sin destino;
    importe > 0 salvo `RECTIFICACION` (< 0).
  - Únicos parciales para idempotencia: `(entidad_id, cobro_id)` en origen `COBRO`; `(entidad_id, remesa_id,
    categoria_id)` en `REMESA`; `(entidad_id, rectifica_id, cobro_id)` en `RECTIFICACION`.
  - Índices `(entidad_id, ejercicio, fecha)` y `(entidad_id, cuenta_id, ejercicio)`.
  - *Trigger* `movimiento_ejercicio_abierto`: `BEFORE INSERT/UPDATE/DELETE` → error si el ejercicio (el
    viejo y el nuevo) está `CERRADO`. Otro en `saldo_ejercicio` igual. Otro en `ejercicio_contable` que
    impide volver de `CERRADO` a `ABIERTO`.
- Partida doble futura: cada movimiento se podrá descomponer en apuntes (debe/haber) con `codigo_pgc` de
  la cuenta (570 caja, 572 bancos) y de la categoría, sin cambiar su origen.

### Dominio (`tesoreria`)
- `EjerciciosService`: `ejercicioDe(fecha)`, `exigirAbierto(fecha)` (bloquea la fila con `FOR UPDATE` para
  que un cierre y un cobro concurrentes no se crucen), `cerrar(ejercicio, confirmacion)`.
- `LibroService`: CRUD de movimientos manuales y traspasos; `apuntarCobro(cobro)`, `apuntarRemesa(remesa)`,
  `rectificarCobro(cobro, fecha)` llamados desde `CobrosService`, `RemesasService` y `DevolucionesService`
  dentro de su transacción. Saldos con una consulta agregada por cuenta.
- `CuentasTesoreriaService`, `CategoriasMovimientoService` (crean las iniciales en una transacción de
  escritura, como `CategoriasCuotaService`).
- Todas las tablas nuevas llevan `entidad_id` y pasan por el filtro común (ADR-0003).

### API (todo `@RequierePermiso(TESORERIA, …)`)
| Método y ruta | Nivel | Errores |
|---|---|---|
| `GET /api/tesoreria/cuentas` · `POST` · `PUT /{id}` (incluye saldo y ejercicio de apertura) · `POST /{id}/archivo` | VER / EDITAR | 404, 409 `nombre_repetido`, 409 `cuenta_en_uso` (archivar la de cobros), 422 |
| `GET /api/tesoreria/categorias-movimiento` · `POST` · `PUT /{id}` · `POST /{id}/archivo` | VER / EDITAR | 404, 409 `nombre_repetido`, 409 `categoria_sistema` |
| `GET /api/tesoreria/movimientos?ejercicio&cuenta&tipo&categoria&origen&desde&hasta&q&pagina` | VER | 400 |
| `GET /api/tesoreria/movimientos/{id}` | VER | 404 |
| `POST /api/tesoreria/movimientos` · `PUT /{id}` · `DELETE /{id}` | EDITAR | 404, 409 `ejercicio_cerrado`, 409 `movimiento_automatico`, 409 `conflicto_version`, 422 |
| `GET /api/tesoreria/ejercicios` · `GET /{ejercicio}` (resumen) | VER | 404 |
| `POST /api/tesoreria/ejercicios/{ejercicio}/cierre` (`{confirmacion: "CERRAR 2025"}`) | EDITAR | 409 `ejercicio_no_terminado`, 409 `ejercicio_anterior_abierto`, 409 `ejercicio_cerrado`, 422 `confirmacion_incorrecta` |

Cambian: registrar y anular cobro, cargar remesa, devoluciones y rechazos → 409 `ejercicio_cerrado` si la
fecha cae en un ejercicio cerrado. Auditoría: alta/edición/borrado de movimientos, saldos iniciales y
cierre. Códigos nuevos en `CODIGOS_CONOCIDOS` de `error-api.ts`.

### Frontend
- `libro` (tabla en escritorio, tarjetas en móvil, totales arriba, botones «Nuevo ingreso», «Nuevo
  gasto», «Traspaso»), formulario de movimiento (importe con coma o punto), detalle con enlace al
  recibo/remesa de origen.
- `cuentas` con saldos y saldo inicial editable; `categorias` en dos listas; `ejercicios` con resumen y
  diálogo de cierre que pide escribir «CERRAR 2025».
- Estados vacío/carga/error con `mn-estado-contenido`; confirmación al borrar; WCAG 2.2 AA.

## Pruebas obligatorias
- **Autorización:** VER lee y no escribe; sin permiso 403; `PermisosPorEndpointIT` cubre los nuevos.
- **Acceso cruzado:** usuario de A no lee, edita, borra, archiva ni cierra nada de B, ni con el id de
  B (404); un movimiento de A no puede usar una cuenta o categoría de B.
- **Cierre:** un ejercicio cerrado rechaza crear, editar, borrar, cambiar saldo inicial, registrar y
  anular cobros con fecha en él (409), y el *trigger* rechaza un `UPDATE` directo por SQL. No se cierra
  uno no terminado ni fuera de orden. Saldos finales = iniciales del siguiente.
- **Apuntes automáticos:** cobro efectivo/transferencia → un apunte; cobro conjunto → uno por cobro;
  remesa cargada → uno por categoría con la suma exacta; anular cobro y devolución → rectificación negativa;
  repetir la operación no duplica (idempotencia); la anulación de un cobro de un ejercicio cerrado se apunta
  en el abierto.
- **Saldos:** caso con saldo inicial, ingresos, gastos, traspasos y rectificaciones cuadra al céntimo.
- **Validaciones:** importe ≤ 0 o con más de 2 decimales, traspaso a la misma cuenta, categoría de tipo
  distinto, cuenta o categoría archivada (422).
- **Migración** en PostgreSQL 18 (Testcontainers) y `ArchUnit`.
- Frontend: specs de servicio y componentes (libro, formulario, cierre); e2e del alta de un gasto y del
  cierre con axe.

## Amenazas (STRIDE breve)
- **Tampering:** cambiar el pasado tras el cierre → servicio + *trigger* en BD; sin reabrir. Editar un
  apunte automático para cuadrar → 409 `movimiento_automatico`.
- **Repudio:** auditoría de cada alta, edición, borrado y cierre con usuario y valores.
- **Elevation / acceso cruzado:** entidad de la sesión, nunca del navegador; ids de cuenta y categoría
  validados dentro de la entidad (FK compuesta `(entidad_id, id)`).
- **Info disclosure:** IBAN de cuentas cifrado y enmascarado; sin datos personales en los conceptos
  automáticos más allá del número de recibo.
- **DoS:** libro paginado; filtros indexados.

## Decisiones que confirmar con Víctor
1. **Remesa cargada = un apunte por remesa y categoría** (no uno por recibo), para que cuadre con el extracto.
2. **Anular un cobro genera un apunte negativo** con fecha de la anulación (no se borra el original).
3. **El cierre no se puede deshacer** desde la aplicación (ni el SuperAdmin).
4. **Movimientos manuales editables y borrables** mientras el ejercicio esté abierto (auditado).
5. Categorías iniciales y códigos PGC de la lista (orientativos, a revisar con quien lleve las cuentas).

## Cambios al implementar
- El saldo inicial se guarda por cuenta (**saldo de apertura** en su ejercicio de apertura) en lugar de una
  tabla de saldos iniciales por ejercicio: se edita en la cuenta mientras ese ejercicio esté abierto y los
  siguientes ejercicios lo heredan sumando movimientos. `saldo_ejercicio` guarda solo los saldos finales al
  cerrar. Los saldos van en `GET /ejercicios/{n}` (sin `/saldos` aparte).
- `409 ejercicio_descuadrado` si cambia el inicio de ejercicio de la entidad y una fecha ya no encaja.

## Hecho cuando
- Un ejercicio cerrado rechaza cualquier cambio (servicio y base de datos), probado.
- Cada cobro, carga de remesa, anulación y devolución deja exactamente su apunte, sin duplicados.
- Saldos por cuenta cuadran al céntimo; autorización y acceso cruzado probados; CI verde.
