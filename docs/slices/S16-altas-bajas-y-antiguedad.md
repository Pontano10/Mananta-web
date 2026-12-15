# S16 · Altas, bajas y antigüedad

**Épica:** E3 · **Depende de:** S15 · **Estado:** hecho

## Objetivo
Que Secretaría registre las **bajas** (con fecha y motivo) y los **reingresos** de los hermanos sin
perder la historia, que cada ficha muestre su **antigüedad** calculada con la regla que elija la
entidad y que el censo se pueda **ordenar por antigüedad** y, si la entidad lo quiere, **renumerar**
por ese orden.

## Leer antes
ESPECIFICACION §8 · PREGUNTAS §17 · `decisiones-por-defecto.md` (2026-12-09, antigüedad en reingresos)
· ficha S15 · `Hermano`, `HermanoService`, `HermanosController` · S10 (`ConfiguracionEntidad`) · S13
(retirar acceso = membresía `BAJA`).

## Alcance
- Incluye:
  - **Historial de periodos** de pertenencia: cada alta abre un periodo, cada baja lo cierra y cada
    reingreso abre otro. Los hermanos existentes reciben un periodo abierto con su fecha de alta.
  - **Dar de baja**: fecha (por defecto hoy, no futura, no anterior al alta del periodo), motivo
    (`VOLUNTARIA`, `IMPAGO`, `FALLECIMIENTO`, `EXPULSION`, `OTRO`) y observación opcional. La ficha
    pasa a `BAJA`; conserva su número (no se reutiliza, como en S15).
  - **Reingreso**: fecha posterior a la última baja; abre un periodo nuevo y la ficha vuelve a
    `ACTIVO` con el mismo número. No se permite reingresar a quien tiene baja por `FALLECIMIENTO`.
  - **Corregir el historial**: editar fechas y motivo de un periodo y añadir periodos antiguos
    (para pasar a Mananta la historia en papel), sin solapes y con como mucho un periodo abierto.
  - **Regla de antigüedad** configurable por entidad en «Configuración»:
    `PERIODO_ACTUAL` (por defecto, decisión ya anotada), `SUMA_PERIODOS` (suma todos los periodos)
    o `PRIMERA_ALTA` (desde la primera alta, sin descontar las bajas).
  - **Antigüedad** en la ficha («12 años y 3 meses») y **fecha de antigüedad** equivalente guardada
    en la ficha (se recalcula al dar de baja, reingresar, corregir el historial o cambiar la regla),
    para ordenar e indexar sin cálculos en cada consulta.
  - **Censo**: filtro por estado (Activos por defecto / De baja / Todos) y orden por número, nombre o
    antigüedad (empates por número).
  - **Renumeración por antigüedad** (opcional, manual): vista previa «número actual → nuevo» y
    confirmación; se hace en una transacción. Ver decisión D-S16-2.
  - **Auditoría** de bajas, reingresos, correcciones, cambio de regla y renumeración (con la
    correspondencia de números).
  - Pantallas: sección «Historial y antigüedad» en la ficha, diálogos de baja y reingreso con
    confirmación, filtro/orden en «Censo», pantalla «Renumerar» y selector de regla en
    «Configuración». Textos en `es.json`, terminología por tipo, móvil primero.
- No incluye:
  - Efectos en tesorería (no generar recibos a los de baja llega con E6, que leerá el estado).
  - Listados en PDF/Excel y filtros avanzados (S19), importación del historial (S18), supresión RGPD.

## Diseño
- Migración `V14__altas_bajas_antiguedad.sql`:
  - Tabla `hermano_periodo` (`id`, `entidad_id`, `hermano_id`, `fecha_alta`, `fecha_baja` nula,
    `motivo_baja`, `observacion_baja`, auditoría de fechas). FK compuesta `(entidad_id, hermano_id)`
    → `hermano`. Único parcial: un periodo abierto por hermano. `CHECK fecha_baja >= fecha_alta`.
    Índice `(entidad_id, hermano_id, fecha_alta)`.
  - Rellena un periodo abierto (o cerrado, si `estado = 'BAJA'`) por cada hermano existente.
  - `hermano.fecha_antiguedad DATE NOT NULL` (relleno = `fecha_alta`) e índice
    `(entidad_id, estado, fecha_antiguedad, numero)`. `hermano.fecha_alta` pasa a ser la del periodo
    actual (la mantiene el servicio).
  - `entidad.regla_antiguedad VARCHAR(20) NOT NULL DEFAULT 'PERIODO_ACTUAL'` con `CHECK`.
  - `uq_hermano_numero` pasa a `DEFERRABLE INITIALLY IMMEDIATE` para poder renumerar en una
    transacción.
- Cálculo (clase pura `Antiguedad`, probada sin BD): días de pertenencia según la regla, convertidos
  a una fecha equivalente (`hoy − días` para la suma) y a años y meses para mostrar. Fechas en
  `Europe/Madrid`. Para los de baja, la antigüedad se congela en la fecha de baja.
- API (todo sobre la entidad activa, por `id` **y** `entidad_id`, 404 si es de otra):
  - `GET /api/censo/hermanos?estado=ACTIVO|BAJA|TODOS&orden=NUMERO|NOMBRE|ANTIGUEDAD` → `CENSO:VER`.
  - `GET /api/censo/hermanos/{id}/periodos` → `CENSO:VER` (la ficha trae también antigüedad).
  - `POST /api/censo/hermanos/{id}/baja`, `POST …/{id}/reingreso`,
    `POST …/{id}/periodos`, `PUT …/{id}/periodos/{periodoId}`, `DELETE …/{id}/periodos/{periodoId}`
    (solo periodos cerrados y si queda alguno) → `CENSO:EDITAR`.
  - `GET /api/censo/renumeracion` (vista previa) y `POST /api/censo/renumeracion` con la huella de la
    vista previa → `CENSO:EDITAR`.
  - `GET/PUT /api/entidad/configuracion` amplía con `reglaAntiguedad` → `CONFIGURACION:VER/EDITAR`.
- Errores: `404 no_encontrado`, `409 ya_de_baja`, `409 ya_activo`, `409 reingreso_no_permitido`
  (fallecimiento), `409 renumeracion_desactualizada` (el censo cambió desde la vista previa),
  `409 conflicto_version`, `422 validacion` (`fecha_futura`, `fecha_anterior_alta`,
  `periodos_solapados`, `periodo_abierto_duplicado`), `403` por permiso.
- Concurrencia e idempotencia: versión optimista en `hermano`; dar de baja dos veces → `409 ya_de_baja`;
  la renumeración compara la huella (lista de ids y números) de la vista previa y no hace nada si ya
  está aplicada.

## Pruebas obligatorias
- Migración (Testcontainers, PostgreSQL 18): cada hermano existente tiene su periodo; un solo periodo
  abierto por hermano; FK con otra entidad falla.
- `Antiguedad` (unitaria): las tres reglas con varios periodos, bisiestos, baja el mismo día del alta,
  hermano de baja congelado.
- Reingreso con `PERIODO_ACTUAL` cuenta solo el periodo nuevo; con `SUMA_PERIODOS` suma; cambiar la
  regla reordena el censo.
- Validaciones: baja futura, baja anterior al alta, reingreso anterior a la baja, solapes,
  reingreso tras fallecimiento.
- Renumeración: vista previa = resultado; aplicar dos veces no cambia nada; censo cambiado entre
  medias → 409; números únicos al terminar.
- Autorización: con `CENSO:VER` sin `EDITAR` no da bajas, reingresos ni renumera (403); la regla
  exige `CONFIGURACION:EDITAR`. `PermisosPorEndpointIT` cubre los endpoints nuevos.
- **Acceso cruzado:** el usuario de A no ve, da de baja, reingresa, corrige periodos ni renumera
  hermanos de B adivinando ids (404); la renumeración de A no toca números de B.
- Frontend: servicio, diálogos de baja/reingreso y formato de antigüedad; e2e alta → baja →
  reingreso → orden por antigüedad → renumerar; axe sin errores.

## Amenazas (STRIDE breve)
- **Manipulación:** alterar la antigüedad para ganar puesto (p. ej. en la procesión) → solo
  `CENSO:EDITAR`, todo cambio de periodo y de regla auditado con valores anteriores.
- **Divulgación:** acceso cruzado → filtro por entidad y 404; los motivos de baja no salen del módulo
  de censo.
- **Denegación:** renumeración masiva accidental → vista previa, confirmación explícita y huella.
- **Repudio:** bajas, reingresos, correcciones y renumeración con autor y fecha en la auditoría.

## Decisiones (confirmadas por el responsable el 2026-12-15)
- **D-S16-1 · Acceso de quien causa baja:** por defecto, al dar de baja se **retira** el acceso
  vinculado (membresía `BAJA`, como «retirar» de S13) y el diálogo lo avisa. Al reingresar no se
  devuelve solo: se vuelve a dar acceso desde la ficha.
- **D-S16-2 · Renumerar:** los activos se numeran 1…N por antigüedad; los de baja quedan a
  continuación (N+1…) en su orden anterior, para que ningún número quede repetido. La auditoría
  guarda la correspondencia de números.
- **D-S16-3 · Motivos de baja:** lista fija (voluntaria, impago, fallecimiento, expulsión, otro).
- **D-S16-4 · Regla de antigüedad:** tres reglas, `PERIODO_ACTUAL` por defecto.

## Hecho cuando
Un reingreso suma la antigüedad según la regla de la entidad; el historial conserva todas las altas y
bajas con su motivo; el censo se ordena por antigüedad; la renumeración es previsualizable,
confirmada e idempotente; acceso cruzado probado; CI verde.
