# S50 · Cuota de ingreso y plazos largos

**Épica:** E6 (ampliación) · **Depende de:** S16 (altas, bajas y reingresos), S28 (cuotas extraordinarias) ·
**Estado:** hecho

## Objetivo
Que Tesorería pueda cobrar una **cuota de ingreso** (por ejemplo, «derecho de propiedad») al hermano que entra, con el
importe y los plazos que la entidad tenga por defecto, y que las cuotas extraordinarias se puedan pagar en **más de 12
meses**.

## Leer antes
S16 (alta, baja, reingreso) · S28 (extraordinarias) · S32 (portal «mis recibos») · ARQUITECTURA §9.

## Decidido por el responsable (2026-12-22)
- Duración máxima de 12 meses al principio; cada entidad la sube hasta 60, sea cual sea la frecuencia.
- Plazos mensuales, trimestrales, semestrales o anuales, con un valor por defecto que se cambia en cada caso.
- La fecha del primer cobro se propone (la de ingreso) y se puede elegir otra.
- En una baja, los plazos pendientes no se anulan solos: decide Tesorería.
- En un reingreso no se cobra otra vez salvo que se marque a mano.

## Alcance
- Incluye:
  - Configuración en **Cuotas**: duración máxima y cuota de ingreso (activa, nombre, importe, frecuencia, plazos).
  - Cobro **al dar de alta** (casilla con los valores por defecto, editables), desde la **cuota del hermano** y desde
    **Extraordinarias → Cuotas de ingreso → Altas recientes sin cuota de ingreso**.
  - Frecuencia y plazos largos también en las extraordinarias normales.
  - Portal: «Mis recibos» abre el año en curso y separa los plazos futuros de lo que ya toca pagar.
- No incluye: cobro automático sin que nadie lo confirme; cobro en la importación masiva; varias cuotas de ingreso
  predefinidas por categoría.

## Diseño

### Migración `V41__cuota_de_ingreso.sql`
- `cuota_configuracion`: `duracion_maxima_meses` (12–60) e `ingreso_activa/concepto/importe/frecuencia/plazos`.
- `cuota_extraordinaria`: `frecuencia` (las existentes, `MENSUAL`), `ingreso` y `forma_pago` (nula = según el
  mandato). `CHECK`: plazos × meses de la frecuencia ≤ 60; una cuota de ingreso siempre va a hermanos concretos.

### Reglas
- **Sin recibo nuevo:** la cuota de ingreso es una extraordinaria emitida para un solo hermano (`ingreso = true`). Los
  cobros, remesas, devoluciones, libro e informes no cambian.
- **Duración** = plazos × meses de la frecuencia. Un pago único siempre cabe. Se vuelve a comprobar al emitir un
  borrador, por si la entidad ha bajado el máximo.
- **Ejercicio:** solo el **primer** cobro tiene que caer en el ejercicio actual o uno contiguo; cada plazo se numera en
  el ejercicio de su fecha.
- **No cobrar dos veces:** la petición dice cuántas cuotas de ingreso tenía el hermano (`previas`). Si ya no coincide,
  `409 ingreso_ya_cobrado`. Va bajo el bloqueo por entidad de la numeración.
- A una cuota de ingreso no se le añaden ni quitan hermanos (`409`).

### API (`/api/tesoreria`, módulo Tesorería)
| Método y ruta | Permiso |
|---|---|
| `PUT /cuotas/ingreso` (configuración) | `TESORERIA:EDITAR` |
| `GET /cuota-ingreso/altas-sin-cuota` | `TESORERIA:VER` |
| `GET /cuota-ingreso/hermanos/{id}` (propuesta e historial) | `TESORERIA:VER` |
| `POST /cuota-ingreso/hermanos/{id}` | `TESORERIA:EDITAR` |
| `GET /extraordinarias?ingreso=true` | `TESORERIA:VER` |

### Frontend
Componentes comunes `plazos-pago` (frecuencia y número de plazos dentro del máximo) y `cobro-ingreso` (importe, plazos,
primer cobro y forma de pago), usados en el alta, en la cuota del hermano y en las altas recientes. Si la ficha se crea
pero el cobro falla, la ficha se conserva y se avisa.

## Pruebas
`CuotaIngresoIT` (configuración, 60 plazos, frecuencias, límites, no duplicar y concurrencia, forma de pago, altas
recientes, portal, autorización, acceso cruzado y restricciones de la migración), unitarias de componentes y e2e
`cuota-ingreso.spec.ts` (móvil y escritorio, con axe).

## Amenazas (STRIDE breve)
- **Acceso cruzado:** la entidad sale de la sesión; un hermano de otra entidad da `404`.
- **Elevación:** quien solo tiene Censo no ve ni puede cobrar la cuota; el servidor exige `TESORERIA:EDITAR`.
- **Manipulación:** importe, plazos y fechas se validan en el servidor y en la base de datos.
- **Repudio:** cobrar y configurar quedan en la auditoría.

## Decisiones por defecto (pendientes de confirmar)
1. Con el máximo en 12 meses, la frecuencia anual solo admite un pago: para 2 pagos anuales hay que subirlo a 24.
2. La casilla del alta sale marcada solo si la fecha de alta es de los últimos 3 meses.
3. Quien da altas sin permiso de Tesorería no ve la opción; Tesorería la cobra desde «Altas recientes» (90 días).
4. La importación masiva no cobra la cuota de ingreso.
5. Si no se elige forma de pago, va por el banco cuando quien paga tiene mandato vigente; si no, en ventanilla.
6. Las cuotas de ingreso van en su propia pestaña de Extraordinarias.
