# S35 · Informes de tesorería

**Épica:** E7 (cierra la épica) · **Depende de:** S33 (libro, cuentas, categorías, ejercicios), S34 (facturas
recibidas), S29 (morosidad) · **Estado:** hecho

## Objetivo
Que Tesorería y la junta vean **en una sola pantalla** cómo va el dinero de la entidad: la **cuenta de
ingresos y gastos** de un ejercicio por categorías y por meses, el **estado de tesorería** (saldos, pendiente
de cobro y pendiente de pago), la **morosidad** con su antigüedad y la **comparativa entre ejercicios**, y
que todo se pueda **descargar en Excel y en PDF** para la asamblea o para quien lleve las cuentas. También
se puede descargar el **libro** con los filtros puestos.

## Leer antes
ESPECIFICACION §7 · ARQUITECTURA §9 («Libro» y «Ejercicio») · S33 (`movimiento`, rectificaciones negativas,
traspasos, `saldo_ejercicio`, `EjerciciosContablesService`) · S34 (`factura_recibida`, estados) · S29
(`MorosidadService`, Excel de morosidad) · S18/S19 (fastexcel, `comun/pdf` con PDFBox, límite por minuto y
auditoría de descargas).

## Alcance
- Incluye:
  - **Página «Informes»** (`/gestion/tesoreria/informes`) con cuatro pestañas y el ejercicio elegido arriba
    (por defecto el actual). Los filtros quedan en la URL. Si el ejercicio está abierto, se avisa de que el
    informe es **provisional**.
  - **Cuenta de ingresos y gastos** del ejercicio:
    - Por categoría: ingresos, gastos y resultado (ingresos − gastos), con el % de cada categoría sobre su
      total, y al lado el **ejercicio anterior** y la diferencia (en euros y %).
    - Criterio: el del libro (fecha del movimiento). Las **rectificaciones restan** en su categoría; los
      **traspasos no cuentan**. Una categoría archivada sale si tiene movimientos en el ejercicio.
    - Opción **«por meses»**: tabla de los 12 meses del ejercicio (según su inicio) con ingresos, gastos y
      resultado de cada mes y el acumulado.
    - Filtro opcional por **cuenta** (p. ej. solo Caja).
    - Cada importe enlaza al **libro ya filtrado** (ejercicio, categoría y, si aplica, mes).
  - **Estado de tesorería** del ejercicio:
    - Por cuenta: saldo inicial, ingresos, gastos, traspasos entrantes/salientes y saldo final (o saldo a hoy
      si el ejercicio está abierto). Total de todas las cuentas.
    - **Pendiente de cobro**: recibos pendientes o parciales (importe sin cobrar) y devueltos del ejercicio.
    - **Pendiente de pago**: facturas recibidas pendientes, con lo ya vencido aparte.
    - **Posición neta**: saldo total + pendiente de cobro − pendiente de pago (orientativo).
  - **Morosidad** (amplía la pantalla de S29, que se mueve aquí y conserva su URL con redirección):
    - Por pagador, como hoy, con columnas de **antigüedad de la deuda** según el vencimiento del recibo:
      hasta 30 días, 31–90, 91–365 y más de un año, y el total. Totales por tramo arriba.
    - Fecha de corte (hoy por defecto) y ejercicio opcional, como en S29.
    - Excel (como hoy, con los tramos añadidos) y **PDF** nuevo.
  - **Comparativa entre ejercicios**: hasta **5 ejercicios** seguidos (por defecto el actual y los 2
    anteriores), en columnas: ingresos y gastos por categoría, resultado, saldo final de cada ejercicio y
    número de hermanos con recibos emitidos. Los ejercicios abiertos van marcados «provisional». Solo salen
    ejercicios que existen en la entidad.
  - **Exportación**: cada pestaña tiene «Descargar Excel» y «Descargar PDF» con lo que se ve en pantalla.
    - PDF A4 con el nombre (y logotipo, si lo hay) de la entidad, título, ejercicio, fecha de generación,
      «Provisional» si el ejercicio está abierto y número de página. Importes con formato español.
    - Excel con números de verdad (no texto) y una hoja por bloque (p. ej. «Ingresos», «Gastos», «Meses»).
  - **Libro en Excel**: botón en el libro de S33 que descarga los movimientos con los filtros actuales
    (fecha, cuenta, tipo, categoría, concepto, importe, origen, nota), hasta 20.000 filas.
  - Enlace «Informes» en el menú de Tesorería y tarjeta-resumen (resultado del ejercicio y pendiente de
    cobro/pago) en la portada de Tesorería. Textos en `es.json`.
- No incluye:
  - Presupuesto por categorías y desviación sobre presupuesto (se puede añadir más adelante).
  - Partida doble real, balance de situación ni cuentas anuales oficiales (PGC de ESFL): solo se muestran los
    códigos PGC como referencia en la cuenta de ingresos y gastos.
  - Modelo 182 de donativos (E10) y modelo 347.
  - Gráficos: las tablas bastan para la asamblea; se puede añadir alguno más adelante.
  - Envío automático de informes por correo.

## Diseño

### Sin migración
Todo sale de consultas agregadas sobre `movimiento`, `saldo_ejercicio`, `recibo`/`cobro` y
`factura_recibida`, con los índices de V29 y V30 (`(entidad_id, ejercicio, fecha)`, `(entidad_id, cuenta_id,
ejercicio)`, `(entidad_id, estado, fecha_vencimiento)`). Si el plan de consulta lo pide, se añade un índice en
`V31` (sin editar las anteriores).

### Dominio (`tesoreria`)
- `InformesTesoreriaService` (solo lectura): `cuentaResultados(ejercicio, cuenta, porMeses)`,
  `estadoTesoreria(ejercicio)`, `comparativa(desde, hasta)`. Usa `EjerciciosContablesService` para las
  fechas del ejercicio y `LibroService` para los saldos (misma fórmula, para que cuadre al céntimo con el
  libro). No crea ejercicios al consultar: uno que no existe → 404 `ejercicio_no_encontrado`.
- Recibos y facturas pendientes a través de sus servicios (`RecibosService`, `FacturasRecibidasService`), no
  leyendo sus tablas desde otro sitio.
- `MorosidadService`: tramos de antigüedad en la misma consulta (`SUM(...) FILTER (WHERE ...)`) y `pdf()`.
- `ExportacionInformesService`: Excel con fastexcel y PDF con `comun/pdf` (`TablaPdf`, `DocumentoPdf`).
- Todas las consultas filtran por la entidad de la sesión (ADR-0003); importes en `BigDecimal`.

### API (todo `@RequierePermiso(TESORERIA, VER)`)
| Método y ruta | Errores |
|---|---|
| `GET /api/tesoreria/informes/resultados?ejercicio&cuenta&meses` | 400, 404 `ejercicio_no_encontrado` |
| `GET /api/tesoreria/informes/estado?ejercicio` | 404 |
| `GET /api/tesoreria/informes/comparativa?desde&hasta` (≤ 5 ejercicios) | 400 `demasiados_ejercicios` |
| `GET /api/tesoreria/informes/{resultados,estado,comparativa}/{excel,pdf}?…` | 400, 404, 429 |
| `GET /api/tesoreria/morosidad` (con tramos) · `/excel` · `/pdf` | 429 |
| `GET /api/tesoreria/movimientos/excel?…` (mismos filtros que el libro) | 422 `demasiadas_filas`, 429 |

Las descargas van limitadas a **10 por minuto y usuario** (`limite_ventana`) y quedan en la **auditoría**
(qué informe, ejercicio y usuario; sin datos personales en el registro). Códigos nuevos en
`CODIGOS_CONOCIDOS` de `error-api.ts`.

### Frontend
- `informes` con pestañas accesibles (`role="tablist"`), selector de ejercicio y botones de descarga; tablas
  en escritorio y tarjetas en móvil; importes alineados a la derecha con formato español y negativos
  marcados con signo (no solo color).
- Morosidad pasa a ser una pestaña de `informes` (la ruta vieja redirige).
- Botón «Descargar Excel» en el libro. Tarjeta-resumen en la portada de Tesorería.
- Estados vacío/carga/error con `mn-estado-contenido`; WCAG 2.2 AA.

## Pruebas obligatorias
- **Autorización:** Tesorería VER ve y descarga; sin permiso 403; `PermisosPorEndpointIT` cubre los nuevos.
- **Acceso cruzado:** un usuario de A no ve en ningún informe ni descarga movimientos, recibos, facturas ni
  saldos de B (los totales de A no cambian al añadir datos en B); la cuenta de B como filtro → 404/422.
- **Cuadre al céntimo:** resultado del informe = ingresos − gastos del libro; saldo final del estado = saldo
  de la cuenta en el libro y = `saldo_final` guardado al cerrar; suma de meses = total anual; suma de tramos
  de morosidad = pendiente total; rectificaciones restan en su categoría; traspasos no cuentan.
- **Ejercicios:** comparativa con ejercicios cerrados y uno abierto (marcado provisional); más de 5 → 400;
  un ejercicio inexistente → 404 sin crearlo; ejercicio que no empieza en enero (meses en su orden).
- **Exportación:** Excel legible (números, no texto) y PDF que abre con PDFBox, con el título y el total;
  límite por minuto (429); libro con más de 20.000 filas → 422; auditoría de cada descarga.
- Frontend: specs del servicio y del componente de informes (pestañas, URL, provisional, descargas); e2e
  de abrir los informes y descargar un PDF, con axe.

## Amenazas (STRIDE breve)
- **Info disclosure / acceso cruzado:** todo filtrado por la entidad de la sesión; la morosidad lleva nombres
  de hermanos → solo Tesorería VER, descarga auditada, sin DNI ni IBAN en ningún informe.
- **Repudio:** auditoría de cada descarga (usuario, informe, ejercicio).
- **DoS:** consultas agregadas indexadas, máximo 5 ejercicios en la comparativa, 20.000 filas en el libro,
  10 descargas por minuto.
- **Tampering:** los informes son de solo lectura; nada se recalcula ni se guarda al consultarlos.

## Decisiones que confirmar con Víctor
1. **Criterio de caja** (el del libro): cada ingreso o gasto cuenta en la fecha del movimiento; las
   rectificaciones restan en su categoría y los traspasos no cuentan. Lo pendiente de cobro y de pago se
   muestra aparte, en el estado de tesorería.
2. **Cuatro informes** en una página: ingresos y gastos (por categoría y por meses, con el ejercicio
   anterior al lado), estado de tesorería, morosidad con antigüedad (0–30, 31–90, 91–365, más de un año) y
   comparativa de hasta 5 ejercicios.
3. **Excel y PDF** de cada informe, más el **libro en Excel**; PDF con nombre y logotipo de la entidad y
   marca «Provisional» si el ejercicio está abierto.
4. Basta **Tesorería VER** para ver y descargar los informes (también la morosidad, con nombres); descargas
   limitadas y auditadas.
5. **Sin presupuesto ni gráficos** en este sprint (se pueden añadir después).

## Cambios al implementar
- «Por meses» solo cambia la pantalla y el PDF: la API siempre devuelve los meses y el Excel siempre lleva su hoja.
- Lo pendiente del estado de tesorería es a la fecha de hoy: recibos sin cobrar del ejercicio y anteriores (devueltos
  incluidos) y facturas pendientes emitidas hasta el fin del ejercicio.
- Comparativa con «Desde» posterior a «Hasta»: `422 validacion` (no `400`). Más de 5 ejercicios: `400
  demasiados_ejercicios`. «Hermanos con recibos» cuenta hermanos distintos con recibos ordinarios o extraordinarios
  no anulados de ese ejercicio.
- Las descargas de morosidad (Excel y el PDF nuevo) comparten el límite de 10 por minuto de los informes (antes, 30
  por minuto solo para el Excel).
- En móvil las tablas se desplazan en horizontal (como los saldos de Ejercicios) en lugar de pasar a tarjetas.
- La tarjeta-resumen va en la página de recibos (portada de Tesorería), donde el enlace «Morosidad» pasa a ser
  «Informes». La ruta `/gestion/tesoreria/morosidad` redirige a la pestaña.
- El libro lee de la URL ejercicio, cuenta, categoría, tipo y fechas (para los enlaces de los informes) y muestra
  «Quitar fechas» cuando hay fechas puestas. En el Excel del libro los gastos van en negativo.
- PDF con un componente nuevo `comun/pdf/InformePdf` (varias tablas, números a la derecha, totales en negrita).

## Hecho cuando
- Los cuatro informes cuadran al céntimo con el libro y los saldos de cierre, se descargan en Excel y PDF, y
  el libro se descarga en Excel.
- Autorización y acceso cruzado probados; CI verde. E7 completa.
