# S27 · Cuotas ordinarias y generación de recibos

**Épica:** E6 · **Depende de:** S17 (y S10, S16) · **Estado:** pendiente

## Objetivo
Que Tesorería configure la **cuota anual** de su entidad por categoría, que cada hermano pueda pagarla
**de una vez o fraccionada** (semestral, trimestral o mensual) y que los recibos se **generen mes a mes
con un clic**, sin duplicados aunque se repita la operación. Es la base de cobros (S29), remesas SEPA
(S30) y «mis recibos» del portal (S32).

## Leer antes
ESPECIFICACION §7 (Tesorería: cuotas ordinarias, pagador) y §8 (categoría y pagador en la ficha) ·
ARQUITECTURA §9 (recibo y clave única), §5 (permisos) · fichas S10 (inicio del ejercicio en la
entidad), S16 (altas, bajas, `fecha_alta`) y S17 (categorías, pagador, mandato SEPA).

## Alcance
- Incluye:
  - **Cuota anual por categoría y ejercicio** (`/gestion/tesoreria/cuotas`): importe en euros al año
    (`NUMERIC(12,2)`, de 0,00 a 9.999,99). Importe 0 = la categoría no paga (por ejemplo,
    honoríficos): no se genera recibo. Botón «Copiar importes del ejercicio anterior».
  - **Fraccionamiento** (decisión de Víctor, 2026-12-16): `ANUAL`, `SEMESTRAL`, `TRIMESTRAL` o
    `MENSUAL`.
    - La entidad fija el **fraccionamiento por defecto** (`ANUAL` al empezar).
    - **Cada hermano puede tener el suyo**, que sustituye al de la entidad (sección «Cuota y recibos»
      de su ficha, con `TESORERIA:EDITAR`; «Como la entidad» quita la excepción).
    - Importe de cada plazo = cuota anual ÷ número de plazos, truncado a céntimos; los céntimos que
      sobren van en el **último plazo** (100 € mensual → 11 × 8,33 € + 8,37 €).
    - **Dentro de un ejercicio el fraccionamiento no cambia** una vez generado el primer recibo del
      hermano: si se cambia, la pantalla avisa «Se aplicará desde el ejercicio 2027» y la generación
      sigue usando el de sus recibos ya emitidos.
  - **Ejercicio:** sale del inicio configurado en la entidad (S10, mes y día). Se identifica por el año
    en que empieza; si no empieza el 1 de enero se muestra «2026/2027». Los meses del ejercicio (1–12)
    se cuentan desde esa fecha; los plazos empiezan en los meses 1 (anual), 1 y 7 (semestral), 1, 4, 7
    y 10 (trimestral) o cada mes (mensual).
  - **Prorrateo en altas** (opción de la entidad, apagada por defecto): el plazo en el que cae el alta
    se cobra solo por los meses que quedan de ese plazo, contando el mes de alta
    (`importe_plazo × meses_restantes / meses_del_plazo`, redondeo `HALF_UP`). Los plazos anteriores
    al alta nunca se cobran. Sin prorrateo, el plazo del alta se cobra entero.
  - **Generar recibos** (`/gestion/tesoreria/recibos`, «Generar recibos hasta…»):
    - Se elige ejercicio y **mes** → se crean todos los plazos que empiezan en ese mes **o antes** y aún
      no existen. Así, generar cada mes basta, y un alta tardía con cuota anual recibe su recibo en la
      siguiente generación.
    - **Vista previa:** «Se generarán 118 recibos por 1.230,40 €; 5 hermanos no pagan (importe 0)».
      Si alguna categoría con hermanos no tiene importe en el ejercicio, se avisa y no se deja generar
      (`422 importes_incompletos`).
    - **Quién recibe recibo:** hermanos `ACTIVO` en el momento de generar, con `fecha_alta` ≤ último
      día del plazo y categoría con cuota > 0.
    - **Un recibo por hermano y plazo**; en él queda el **pagador** (su pagador de S17 o él mismo) y la
      **forma de pago prevista** (`DOMICILIACION` si el pagador tiene mandato SEPA activo,
      `VENTANILLA` si no; S30 lo vuelve a comprobar).
    - **Idempotente:** clave única `(entidad, hermano, ejercicio, mes_inicio)` para los ordinarios.
      Repetir nunca duplica ni toca lo existente, aunque cambie el importe o la categoría. Dos
      generaciones a la vez no duplican (bloqueo por entidad + `ON CONFLICT DO NOTHING`).
    - **Número de recibo** correlativo por entidad y ejercicio (`2026/000123`), en orden de mes y
      número de hermano; no se reutiliza.
    - **Concepto:** «Cuota ordinaria 2026» (anual) o «Cuota ordinaria 2026, plazo 3 de 12».
  - **Deshacer la última generación** (confirmación): borra los recibos que creó, **mientras todos
    sigan pendientes** y sin remesa (en S27 siempre; desde S29/S30: `409 recibos_con_movimientos`).
  - **Listado de recibos** paginado (50): número, hermano, pagador, concepto, importe, forma de pago y
    estado (`PENDIENTE` en S27), con filtros por ejercicio, mes y texto (nombre o número) y total del
    filtro. Solo lectura en S27.
  - **Ficha de hermano (gestión):** sección «Cuota y recibos» (con `TESORERIA:VER`): categoría, cuota
    anual, fraccionamiento (editable con `TESORERIA:EDITAR`) y sus recibos.
  - Auditoría: `cuota.configurar`, `cuota.fraccionamiento_hermano`, `recibos.generar` (hasta qué mes,
    número e importe total), `recibos.deshacer`.
- No incluye:
  - Que el hermano pida el fraccionamiento desde el portal (se valorará en S32; hoy lo pide a
    Tesorería).
  - Cuotas extraordinarias (S28), cobros, anulación con motivo, PDF del recibo y morosidad (S29),
    remesas y FRST/RCUR (S30), devoluciones (S31), portal «mis recibos» (S32).
  - Generación automática programada: siempre la lanza una persona.
  - Cambio automático de categoría por edad (de *Menor* a *Adulto*).
  - Prorrateo de bajas (no se devuelve nada al dar de baja; los plazos pendientes los trata S29).
  - Movimientos en el libro de ingresos (S33): el cobro, no el recibo, generará el ingreso.

## Diseño

### Migración `V23__cuotas_y_recibos.sql`
- `cuota_configuracion (entidad_id PK/FK, fraccionamiento VARCHAR(12) DEFAULT 'ANUAL',
  prorrateo_altas BOOLEAN DEFAULT false, actualizado, actualizado_por)`; se crea al vuelo.
- `cuota_importe (entidad_id, ejercicio INTEGER, categoria_cuota_id, importe_anual NUMERIC(12,2) CHECK
  0–9999.99)`, PK `(entidad_id, ejercicio, categoria_cuota_id)`, FK compuesta a
  `categoria_cuota (entidad_id, id)`.
- `cuota_fraccionamiento_hermano (entidad_id, hermano_id, fraccionamiento, actualizado,
  actualizado_por)`, PK `(entidad_id, hermano_id)`, FK compuesta a `hermano (entidad_id, id)`.
- `recibo_generacion (id, entidad_id, ejercicio, hasta_mes, recibos INTEGER, total NUMERIC(12,2),
  creado, creado_por)`.
- `recibo (id, entidad_id, ejercicio INTEGER, numero INTEGER, tipo VARCHAR(15) ('ORDINARIA'),
  generacion_id, hermano_id, pagador_id, categoria_cuota_id, fraccionamiento, plazo INTEGER,
  plazos INTEGER, mes_inicio INTEGER, fecha_inicio DATE, fecha_fin DATE, concepto VARCHAR(200),
  importe NUMERIC(12,2) CHECK > 0, prorrateado BOOLEAN, forma_pago VARCHAR(15), estado VARCHAR(15)
  ('PENDIENTE'), creado, creado_por)`; FK compuestas a `hermano (entidad_id, id)` (hermano y pagador)
  y a `recibo_generacion`; `UNIQUE (entidad_id, id)`; `UNIQUE (entidad_id, ejercicio, numero)`; índice
  único parcial `(entidad_id, hermano_id, ejercicio, mes_inicio) WHERE tipo = 'ORDINARIA'`; índices
  `(entidad_id, ejercicio, mes_inicio)`, `(entidad_id, pagador_id)`.
- `recibo_contador (entidad_id, ejercicio, ultimo)` para el correlativo (`UPDATE … RETURNING` dentro de
  la transacción de generación).

### Backend (paquete `tesoreria`)
- `CuotaService`, `GeneracionRecibosService` y `RecibosService`; el cálculo puro de meses, plazos,
  reparto de céntimos y prorrateo va en `CalendarioCuotas`, probado aparte. Lee el censo **solo** por un
  método nuevo del servicio de `censo` (`hermanosParaCuota()`: id, número, nombre, estado, fecha de
  alta, categoría, pagador, si el pagador tiene mandato activo) y las categorías por
  `CategoriasCuotaService`; el inicio del ejercicio, por el servicio de `entidad`.
- API (todas con la entidad de la sesión):

| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /api/tesoreria/cuotas?ejercicio=` (configuración, importes, ejercicios con recibos) | TESORERIA:VER | 400 |
| `PUT /api/tesoreria/cuotas` (fraccionamiento por defecto, prorrateo) | TESORERIA:EDITAR | 400 |
| `PUT /api/tesoreria/cuotas/{ejercicio}/importes` | TESORERIA:EDITAR | 400, 422 `categoria_no_encontrada` |
| `POST /api/tesoreria/cuotas/{ejercicio}/importes/copiar-anterior` | TESORERIA:EDITAR | 422 `sin_importes_anteriores` |
| `GET /api/tesoreria/hermanos/{id}/cuota` (categoría, cuota, fraccionamiento, recibos) | TESORERIA:VER | 404 |
| `PUT /api/tesoreria/hermanos/{id}/fraccionamiento` (valor o `null` = como la entidad) | TESORERIA:EDITAR | 400, 404 |
| `GET /api/tesoreria/recibos/generacion?ejercicio=&hastaMes=` (vista previa) | TESORERIA:EDITAR | 400 `periodo_no_valido` |
| `POST /api/tesoreria/recibos/generacion` `{ejercicio, hastaMes}` | TESORERIA:EDITAR | 400, 422 `importes_incompletos` |
| `DELETE /api/tesoreria/recibos/generacion/ultima` | TESORERIA:EDITAR | 404, 409 `recibos_con_movimientos` |
| `GET /api/tesoreria/recibos?ejercicio=&mes=&texto=&pagina=` | TESORERIA:VER | 400 |

- Ejercicio fuera del actual ± 1 → `400 periodo_no_valido` (evita generar 2099 por error).
- Generación por lotes (`JdbcTemplate.batchUpdate`) en una transacción.

### Frontend
- Menú «Tesorería» (con `TESORERIA:VER`) → «Cuotas» y «Recibos». Rutas `/gestion/tesoreria/cuotas` y
  `/gestion/tesoreria/recibos` como hijas de la ruta con guarda.
- **Cuotas:** selector de ejercicio, tabla de categorías con cuota anual en euros (formato español,
  `inputmode="decimal"`) y, al lado, cuánto sale cada plazo con el fraccionamiento por defecto;
  fraccionamiento por defecto (radios con explicación); interruptor de prorrateo con un ejemplo
  calculado; «Copiar del ejercicio anterior».
- **Recibos:** «Generar recibos hasta…» → diálogo con ejercicio y mes, vista previa y confirmar; listado
  con filtros en la URL, total, estado vacío («Aún no hay recibos. Configura las cuotas y genera el
  primer mes.») y «Deshacer la última generación» con confirmación.
- **Ficha de hermano:** sección «Cuota y recibos» con selector de fraccionamiento y lista de recibos.
- Textos en `es.json`; importes con `CurrencyPipe` `EUR` y locale `es`.

## Pruebas obligatorias
- **Idempotencia:** generar dos veces hasta el mismo mes no duplica; dos generaciones concurrentes
  crean exactamente N recibos; un alta posterior + regenerar crea solo los suyos; cambiar el importe y
  regenerar no toca los existentes.
- **Cálculo** (`CalendarioCuotas`, unitarias): meses con inicio 1-ene y 1-sep, plazos de cada
  fraccionamiento, reparto de céntimos (la suma de plazos = cuota anual), prorrateo en cada
  fraccionamiento (alta el primer y el último mes del plazo), sin prorrateo.
- **Fraccionamiento por hermano:** mezcla de anuales y mensuales en la misma generación; cambio a mitad
  de ejercicio no altera los plazos de ese ejercicio; «como la entidad» vuelve al de la entidad.
- **Selección:** baja excluida, alta posterior al plazo excluida, importe 0 sin recibo, pagador
  correcto, forma de pago según mandato, `importes_incompletos`.
- **Numeración:** correlativa sin huecos al generar; al deshacer no se reutiliza.
- **Autorización:** VER lista pero no configura ni genera; NINGUNO → 403; matriz automática de S14.
- **Acceso cruzado:** usuario de A no ve, genera ni deshace recibos de B; importes con categoría de B →
  422; cuota o fraccionamiento de un hermano de B → 404.
- **Migración** con Testcontainers (importe > 0, unicidad parcial, FK compuestas).
- Frontend: servicio y componentes con lógica (formato de importes, plazos, vista previa, deshacer);
  e2e del flujo configurar → generar → regenerar sin duplicar; axe sin fallos.

## Amenazas (STRIDE breve)
- **Suplantación / elevación:** todo con permiso de Tesorería declarado; la entidad sale de la sesión.
- **Manipulación:** importes validados en servidor; el ejercicio y el mes se validan; recibos
  inmutables en S27 salvo deshacer la última generación completa.
- **Repudio:** auditoría de configurar, generar y deshacer, con totales.
- **Divulgación:** listados solo con `TESORERIA:VER`; sin IBAN ni DNI en las respuestas de recibos.
- **Denegación de servicio:** generación limitada al ejercicio ±1 y por lotes; bloqueo por entidad.
- **Integridad entre entidades:** FK compuestas `(entidad_id, id)` en hermano, pagador y categoría.

## Hecho cuando
- Generar dos veces hasta el mismo mes no duplica recibos (prueba con concurrencia incluida).
- Un hermano con fraccionamiento mensual recibe 12 recibos que suman su cuota anual.
- Configurar, generar, listar y deshacer funcionan de punta a punta con permisos y acceso cruzado
  probados; CI verde.
