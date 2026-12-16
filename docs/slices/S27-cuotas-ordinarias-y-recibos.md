# S27 · Cuotas ordinarias y generación de recibos

**Épica:** E6 · **Depende de:** S17 (y S10, S16) · **Estado:** pendiente

## Objetivo
Que Tesorería configure la **cuota ordinaria** de su entidad (periodicidad e importe por categoría en
cada ejercicio) y **genere los recibos de un periodo** con un clic, sin duplicados aunque repita la
operación. Es la base de cobros (S29), remesas SEPA (S30) y «mis recibos» del portal (S32).

## Leer antes
ESPECIFICACION §7 (Tesorería: cuotas ordinarias, pagador) y §8 (categoría y pagador en la ficha) ·
ARQUITECTURA §9 (recibo y clave única), §5 (permisos) · fichas S10 (inicio del ejercicio en la
entidad), S16 (altas, bajas, `fecha_alta`) y S17 (categorías, pagador, mandato SEPA).

## Alcance
- Incluye:
  - **Configuración de la cuota ordinaria** (`/gestion/tesoreria/cuotas`):
    - **Periodicidad única por entidad:** `ANUAL` (por defecto), `SEMESTRAL`, `TRIMESTRAL` o `MENSUAL`.
      Se puede cambiar mientras el ejercicio elegido no tenga recibos ordinarios; si los tiene,
      `409 periodicidad_con_recibos` (cambiará en el ejercicio siguiente).
    - **Importe por categoría y ejercicio**, en euros por periodo (`NUMERIC(12,2)`, de 0,00 a
      9.999,99). Importe 0 = la categoría no paga (por ejemplo, honoríficos): no se genera recibo.
      Botón «Copiar importes del ejercicio anterior».
    - **Prorrateo en altas** (apagado por defecto): si un hermano se da de alta dentro del periodo, paga
      solo los **meses completos o empezados** que quedan desde su mes de alta hasta el final del
      periodo (`importe × meses_restantes / meses_del_periodo`, redondeo a céntimos `HALF_UP`). En
      `MENSUAL` no tiene efecto.
  - **Ejercicio:** sale del inicio configurado en la entidad (S10, mes y día). Se identifica por el año
    en que empieza; si no empieza el 1 de enero se muestra «2026/2027». Los periodos se calculan desde
    esa fecha (por ejemplo, 1.er trimestre = 3 meses desde el inicio).
  - **Generación de recibos de un periodo** (`/gestion/tesoreria/recibos`, «Generar recibos»):
    - Elegir ejercicio y periodo → **vista previa**: «Se generarán 118 recibos por 4.130,00 €; 2 ya
      existían; 5 hermanos no pagan (importe 0)». Si alguna categoría con hermanos no tiene importe en
      el ejercicio, se avisa y no se deja generar (`422 importes_incompletos`).
    - **Quién recibe recibo:** hermanos en estado `ACTIVO` en el momento de generar, con `fecha_alta`
      ≤ último día del periodo y categoría con importe > 0.
    - **Un recibo por hermano**; en él queda el **pagador** (su pagador de S17 o él mismo) y la **forma
      de pago prevista** (`DOMICILIACION` si el pagador tiene mandato SEPA activo, `VENTANILLA` si no;
      S30 lo vuelve a comprobar al hacer la remesa).
    - **Idempotente:** clave única `(entidad, hermano, periodo)` para los ordinarios. Repetir la
      generación solo crea los que falten (por ejemplo, altas posteriores) y nunca toca los que ya
      existen, aunque haya cambiado el importe o la categoría. Dos peticiones a la vez no duplican
      (bloqueo por entidad y periodo + `ON CONFLICT DO NOTHING`).
    - **Número de recibo** correlativo por entidad y ejercicio (`2026/000123`), asignado en orden de
      número de hermano; no se reutiliza.
    - **Concepto** guardado en el recibo: «Cuota ordinaria 1.er trimestre 2026» (texto desde i18n del
      backend).
  - **Deshacer una generación** (confirmación): borra los recibos ordinarios de ese periodo **mientras
    todos sigan pendientes** y sin remesa (en S27 siempre; desde S29/S30 dejará de poderse:
    `409 recibos_con_movimientos`). Queda en la auditoría.
  - **Listado de recibos** paginado (50): número, hermano (número y nombre), pagador, concepto, importe,
    forma de pago y estado (`PENDIENTE` en S27), con filtros por ejercicio, periodo y texto (nombre o
    número), y total del filtro. Solo lectura en S27.
  - **Ficha de hermano (gestión):** sección «Recibos» con sus recibos (solo si el usuario tiene
    `TESORERIA:VER`).
  - Auditoría: `cuota.configurar`, `recibos.generar` (periodo, número e importe total),
    `recibos.deshacer`.
- No incluye:
  - Cuotas extraordinarias (S28), cobros, anulación con motivo, PDF del recibo y morosidad (S29),
    remesas y FRST/RCUR (S30), devoluciones (S31), portal «mis recibos» (S32).
  - Generación automática programada: siempre la lanza una persona.
  - Cambio automático de categoría por edad (de *Menor* a *Adulto*): se deja para más adelante.
  - Periodicidad distinta por categoría y prorrateo de bajas (no se devuelve nada al dar de baja).
  - Movimientos en el libro de ingresos (S33): el cobro, no el recibo, generará el ingreso.

## Diseño

### Migración `V23__cuotas_y_recibos.sql`
- `cuota_configuracion (entidad_id PK/FK, periodicidad VARCHAR(12), prorrateo_altas BOOLEAN,
  actualizado, actualizado_por)`; se crea al vuelo con los valores por defecto.
- `cuota_importe (entidad_id, ejercicio INTEGER, categoria_cuota_id, importe NUMERIC(12,2) CHECK
  0–9999.99)`, PK `(entidad_id, ejercicio, categoria_cuota_id)`, FK compuesta a
  `categoria_cuota (entidad_id, id)`.
- `recibo (id, entidad_id, numero_ejercicio INTEGER, numero INTEGER, tipo VARCHAR(15) ('ORDINARIA'),
  hermano_id, pagador_id, categoria_cuota_id, ejercicio, periodo VARCHAR(10) ('2026-A', '2026-S1',
  '2026-T2', '2026-M07'), concepto VARCHAR(200), importe NUMERIC(12,2) CHECK > 0, prorrateado
  BOOLEAN, forma_pago VARCHAR(15), estado VARCHAR(15) ('PENDIENTE'), creado, creado_por)`; FK
  compuestas a `hermano (entidad_id, id)` (hermano y pagador); `UNIQUE (entidad_id, id)`;
  `UNIQUE (entidad_id, ejercicio, numero)`; índice único parcial `(entidad_id, hermano_id, periodo)
  WHERE tipo = 'ORDINARIA'`; índices `(entidad_id, periodo)`, `(entidad_id, pagador_id)`.
- `recibo_contador (entidad_id, ejercicio, ultimo)` para el correlativo (`UPDATE … RETURNING` dentro de
  la transacción de generación).

### Backend (paquete `tesoreria`)
- `CuotaService`, `GeneracionRecibosService` (cálculo puro de periodos y prorrateo en
  `CalendarioCuotas`, probado aparte), `RecibosService`. Lee el censo **solo** por un método nuevo del
  servicio de `censo` (`hermanosParaCuota()`: id, número, nombre, estado, fecha de alta, categoría,
  pagador, si el pagador tiene mandato activo) y las categorías por `CategoriasCuotaService`. El
  inicio del ejercicio, por el servicio de `entidad`.
- API (todas con la entidad de la sesión):

| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /api/tesoreria/cuotas?ejercicio=` (configuración, importes y ejercicios con recibos) | TESORERIA:VER | 400 |
| `PUT /api/tesoreria/cuotas` (periodicidad, prorrateo) | TESORERIA:EDITAR | 400, 409 `periodicidad_con_recibos` |
| `PUT /api/tesoreria/cuotas/{ejercicio}/importes` | TESORERIA:EDITAR | 400, 422 `categoria_no_encontrada` |
| `POST /api/tesoreria/cuotas/{ejercicio}/importes/copiar-anterior` | TESORERIA:EDITAR | 422 `sin_importes_anteriores` |
| `GET /api/tesoreria/recibos/generacion?periodo=` (vista previa) | TESORERIA:EDITAR | 400 `periodo_no_valido` |
| `POST /api/tesoreria/recibos/generacion` `{periodo}` | TESORERIA:EDITAR | 400, 422 `importes_incompletos` |
| `DELETE /api/tesoreria/recibos/generacion/{periodo}` | TESORERIA:EDITAR | 404, 409 `recibos_con_movimientos` |
| `GET /api/tesoreria/recibos?ejercicio=&periodo=&texto=&pagina=` | TESORERIA:VER | 400 |
| `GET /api/censo/hermanos/{id}/recibos` | TESORERIA:VER | 404 |

- Periodo fuera del ejercicio actual ± 1 → `400 periodo_no_valido` (evita generar 2099 por error).
- Generación de hasta 5.000 recibos en una transacción, por lotes (`JdbcTemplate.batchUpdate`).

### Frontend
- Menú «Tesorería» (con `TESORERIA:VER`) → «Cuotas» y «Recibos». Rutas `/gestion/tesoreria/cuotas` y
  `/gestion/tesoreria/recibos` como hijas de la ruta con guarda.
- **Cuotas:** selector de ejercicio, periodicidad (radios con explicación), interruptor de prorrateo con
  un ejemplo calculado («alta en mayo con cuota anual de 60 €: paga 40 €»), tabla de categorías con
  importe en euros (formato español, `inputmode="decimal"`), «Copiar del ejercicio anterior».
- **Recibos:** botón «Generar recibos» → diálogo con ejercicio y periodo, vista previa y confirmar;
  listado con filtros en la URL, total, estado vacío («Aún no hay recibos. Configura las cuotas y genera
  el primer periodo.») y «Deshacer generación» por periodo con confirmación.
- Textos en `es.json`; importes con `CurrencyPipe` `EUR` y locale `es`.

## Pruebas obligatorias
- **Idempotencia:** generar dos veces el mismo periodo no duplica; dos generaciones concurrentes
  (hilos) crean exactamente N recibos; un alta posterior + regenerar crea solo 1; cambiar el importe y
  regenerar no toca los existentes.
- **Cálculo** (`CalendarioCuotas`, unitarias): periodos con inicio 1-ene y 1-sep, prorrateo en cada
  periodicidad (alta el primer y el último mes), redondeo, mensual sin prorrateo.
- **Selección:** baja excluida, alta posterior al periodo excluida, importe 0 sin recibo, pagador
  correcto, forma de pago según mandato, `importes_incompletos`.
- **Numeración:** correlativa sin huecos al generar; al deshacer no se reutiliza.
- **Autorización:** VER lista pero no configura ni genera; NINGUNO → 403; matriz automática de S14.
- **Acceso cruzado:** usuario de A no ve, genera, ni deshace recibos de B ni con IDs/periodos de B;
  importes con categoría de B → 422; recibos de un hermano de B → 404.
- **Migración** con Testcontainers (restricciones: importe > 0, unicidad parcial, FK compuestas).
- Frontend: servicio y componentes con lógica (formato de importes, vista previa, deshacer); e2e del
  flujo configurar → generar → regenerar sin duplicar; axe sin fallos.

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** todo con permiso de Tesorería declarado; la entidad sale de la sesión.
- **Manipulación:** importes validados en servidor; el periodo se valida contra el ejercicio; recibos
  inmutables en S27 salvo deshacer completo.
- **Repudio:** auditoría de configurar, generar y deshacer, con totales.
- **Divulgación:** listados solo con `TESORERIA:VER`; sin IBAN ni DNI en las respuestas de recibos.
- **Denegación de servicio:** generación limitada al ejercicio ±1 y por lotes; bloqueo por periodo.
- **Integridad entre entidades:** FK compuestas `(entidad_id, id)` en hermano, pagador y categoría.

## Hecho cuando
- Generar dos veces el mismo periodo no duplica recibos (prueba con concurrencia incluida).
- Configurar, generar, listar y deshacer funcionan de punta a punta con permisos y acceso cruzado
  probados; CI verde.
