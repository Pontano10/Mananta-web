# Estabilización de la contabilidad (E7: S33–S35) antes del primer cobro real

**Rama:** `claude/project-thread-k11ys2` sobre `main` · **Sin migración** · **Un PR.**

## Estado de partida (2026-12-18)

- Frontend: lint, 421 pruebas (53 ficheros) y build en verde. Aviso conocido del bundle (644 kB > 600 kB).
- Backend: suite completa con PostgreSQL 18 (Testcontainers) en curso; el resultado va al PR.
- Revisores de seguridad, técnico y UX sobre `3dbd889..main`. **Sin acceso cruzado entre entidades**: todas
  las consultas filtran por `entidad_id`, FK compuestas en cuentas, categorías, proveedores, facturas y pagos,
  todos los endpoints con permiso, ficheros de factura validados por contenido y sin enlaces públicos,
  Excel sin inyección de fórmulas, IBAN/NIF cifrados.

## Alcance propuesto: lo que se corrige

### A. Descuadres y bloqueos contables (graves)

1. **Cobros y remesas anteriores a la apertura de la cuenta.** Caja y Banco se crean con apertura en el
   ejercicio actual; un cobro o una remesa con fecha del ejercicio anterior (típico en enero) entra en el
   libro y en la cuenta de resultados pero **no** en los saldos, y el cierre guarda saldos que no cuadran.
   Corrección: el apunte automático adelanta la apertura de la cuenta a ese ejercicio (es seguro: si ese
   ejercicio está abierto no puede haber uno posterior cerrado). Una sola fórmula de saldos para cierre e
   informes, y prueba de cuadre libro = resultados = estado = cierre.
2. **Comparativa con años extremos** (`desde=-2147483648`) entraba en un bucle infinito: cualquiera con
   Tesorería VER colgaba el servidor. Se acotan los años y se calcula sin desbordamiento.
3. **Devolución o carga de remesa con fecha en un ejercicio ya cerrado** daba `409` y bloqueaba toda la
   importación del pain.002 (o la carga de la remesa, sin más salida que anularla). Corrección: el apunte va
   a la fecha de hoy, en el ejercicio abierto, indicando la fecha real en el concepto (como ya hace anular un
   cobro). Lo mismo para la rectificación al marcar devuelto a mano.
4. **Cambiar el inicio del ejercicio con ejercicios ya usados** dejaba cobros y remesas en
   `409 ejercicio_descuadrado` para siempre (solo se arreglaba tocando la BD). Se impide el cambio
   (`409 ejercicio_en_uso`) con un mensaje claro en Configuración.

### B. Justificantes y datos (medios)

5. **Sustituir el fichero de una factura** se hacía al instante y borraba el anterior. Ahora pide confirmación
   en pantalla, no se permite en una factura pagada (se deshace antes el pago) y la auditoría guarda la huella
   del anterior y del nuevo. Si la factura no llega a guardarse, el fichero subido no queda huérfano.
6. **Las pantallas de solo lectura escribían en la BD** (creaban el ejercicio y las cuentas Caja/Banco con
   permiso VER). Se crean solo desde acciones de EDITAR; leer sin datos muestra el estado vacío.
7. **Estado de tesorería de un ejercicio pasado:** lo pendiente de cobro y de pago se rotula «a día de hoy».
8. **Morosidad en Excel/PDF:** si supera el máximo de filas, `422 demasiadas_filas` (hoy el total no cuadraba
   con el detalle).
9. Pagar, anular o deshacer el pago de una factura exigen la versión (control de concurrencia); fecha de pago
   no anterior a la emisión; deshacer un pago vuelve a activar los avisos de vencimiento; crear y cerrar
   ejercicios con bloqueo por entidad; la auditoría de movimientos no guarda el concepto libre.

### C. Interfaz

10. **Ayuda del importe equivocada** en movimiento y factura («déjalo vacío para cobrar todo»): texto propio.
11. Formularios con el botón gris sin explicación: el botón queda activo y cada campo muestra su error; si no
    hay cuentas activas al pagar, se dice con enlace a Cuentas.
12. Errores junto a la acción (borrar, pagar, anular, archivar, cerrar ejercicio, descargar) y foco llevado al
    bloque que se abre o al resultado.
13. Descargas con aviso «Preparando…» / «Descargado» (`role="status"`), sin desactivar el botón.
14. Tablas anchas de informes desplazables con teclado; filtros de informes con su envoltorio táctil.
15. Archivar una cuenta pide confirmación; «Quitar IBAN» avisa de que se borrará; la búsqueda no lanza dos
    cargas ni muestra resultados viejos.

### D. Pruebas nuevas

Regresión de cada punto, más: reloj fijo en las pruebas de S33–S35 (hoy dependen de la fecha del sistema y
fallarían un 1 de enero), ejercicio que no empieza el 1 de enero en libro, informes y cierre, apuntes de
`cobrarConjunto`, reintentos reales por la API (anular dos veces, reimportar devoluciones).

## Fuera de alcance (a `deuda-pruebas.md` o al backlog)

- Comisión bancaria de las devoluciones como gasto en el libro: hoy solo se repercute al hermano. Se documenta;
  apuntarla en «Comisiones» al importar queda en el backlog.
- `personasConPermiso` hace N consultas por entidad en la tarea diaria de avisos: optimizar más adelante.
- Plegar los filtros del libro en móvil y mover el error del alta rápida de proveedor (UX menor).

## Pendiente del banco y del responsable (sin cambio de código)

- D-4 (remesa de prueba, BIC del acreedor), D-2 (fichero de devoluciones de ejemplo), restaurar una copia de
  seguridad antes de cobrar con datos reales, y revisar las categorías PGC con quien lleve las cuentas.

## Cómo quedó (2026-12-18)

- Hecho todo lo de A, B y C salvo dos cambios de menor alcance:
  - **Versión obligatoria** al pagar, anular o deshacer una factura: no se exige. El frontend ya la manda siempre y
    el `FOR UPDATE` con el índice de pago vigente impide el doble pago; queda en `deuda-pruebas.md`.
  - **Pantallas de consulta sin escrituras:** consultar ya no crea ejercicios (el de hoy se muestra vacío sin
    guardarlo). Las cuentas «Caja» y «Banco» y las categorías iniciales se siguen creando la primera vez que se
    abren, como valores por defecto idempotentes; su apertura ya no puede descuadrar (punto 1).
- Punto 7: el estado de tesorería ya rotulaba lo pendiente «a fecha de hoy»; sin cambio.
- Sin migración nueva: los arreglos son de servicio e interfaz.
