# S18 · Importación y exportación del censo

**Épica:** E3 · **Depende de:** S17 (y S15, S16) · **Estado:** pendiente

## Objetivo
Que una entidad pueda **cargar su censo de una vez** desde la hoja de cálculo que ya usa (Excel o CSV),
sabiendo antes de guardar qué filas están mal y por qué, y que pueda **sacar su censo a Excel** con los
datos que su permiso le deja ver.

## Leer antes
ESPECIFICACION §8 (censo, importación) y §10 (RGPD) · ARQUITECTURA §4 (`censo`), ficheros (tipos
admitidos, tipo por contenido) · fichas S15 (DNI e IBAN cifrados, huella de búsqueda, número único),
S16 (primer periodo al dar de alta), S17 (categoría, pagador, mandato y sus reglas) ·
`HermanoService.crear`, `ReglasPagador`, `MandatosService`, `CategoriasCuotaService`, `DetectorTipo`.

## Alcance
- Incluye:
  - **Plantilla descargable** `.xlsx`: hoja «Hermanos» con las columnas, una fila de ejemplo ficticia
    y una hoja «Instrucciones» (formato de cada columna, obligatorias, categorías de la entidad). El
    mismo encabezado sirve para CSV.
  - **Columnas**: número, nombre*, primer apellido*, segundo apellido, DNI/NIE, fecha de nacimiento,
    sexo, fecha de alta, correo, teléfono, dirección, código postal, localidad, provincia, IBAN,
    categoría (por nombre; vacía = la de por defecto), número del pagador, referencia del mandato,
    fecha de firma del mandato, observaciones. (*) obligatorias. Los encabezados se reconocen sin
    distinguir mayúsculas, tildes ni espacios; el orden da igual; columnas desconocidas → error de
    fichero.
  - **Formatos**: `.xlsx` (primera hoja) y `.csv` (UTF-8 con o sin BOM, o Windows-1252; separador `;`
    o `,` detectado por el encabezado). Fechas `dd/mm/aaaa`, `aaaa-mm-dd` o fecha de Excel. Máximo
    **5 MB y 5.000 filas**. No se admite `.xls` antiguo (se pide guardarlo como `.xlsx` o CSV).
  - **Validación previa** sin guardar nada: las mismas reglas que el alta manual (S15–S17) más las
    propias del fichero. Informe por fila con columna y motivo, y resumen: filas nuevas, filas que ya
    están en el censo (se omiten) y filas con error.
  - **Hermanos ya existentes (idempotencia, D-S18-1)**: una fila es «ya en el censo» si coincide con un
    hermano de la entidad por **número**, si no por **DNI**, y si no por **nombre completo + fecha de
    nacimiento** (sin tildes ni mayúsculas). Esas filas se **omiten** y nunca modifican la ficha. Si el
    número coincide pero el DNI o el nombre son de otra persona → error («el número 12 ya es de otro
    hermano»). Dos filas iguales dentro del fichero → error en la segunda.
  - **Pagador** por número de hermano, existente o de otra fila del mismo fichero; reglas de S17 (activo,
    sin cadenas ni ciclos, no él mismo).
  - **Mandato**: si la fila trae referencia o fecha de firma, exige IBAN y las dos; reglas de S17
    (formato, única en la entidad y en el fichero, fecha no futura). Sin referencia y con IBAN → se
    importa sin mandato (la ficha mostrará el aviso de S17).
  - **Confirmación**: se vuelve a enviar el mismo fichero (comprobado por huella SHA-256), se valida de
    nuevo y, si no hay **ningún** error, se dan de alta todas las filas nuevas **en una transacción**
    (todo o nada). Con un solo error no se guarda nada y se devuelve el informe. Sin número → siguiente
    libre, en el orden del fichero. Cada alta abre su primer periodo (S16).
  - **Concurrencia**: una sola importación a la vez por entidad (bloqueo consultivo de PostgreSQL en la
    transacción); importar el mismo fichero dos veces da «0 nuevas, N ya en el censo».
  - **Exportación a Excel** del censo con los filtros de la lista (búsqueda, estado, categoría):
    número, nombre, apellidos, DNI, fecha de nacimiento, sexo, estado, fecha de alta y de baja,
    antigüedad, contacto, dirección, categoría, número y nombre del pagador, IBAN **enmascarado**
    (solo los 4 últimos, D-S18-3), referencia y estado del mandato, con acceso o no. Con `CENSO:VER`.
    Nombre del fichero `censo-<slug>-<aaaa-mm-dd>.xlsx`.
  - **Auditoría**: `censo.importar` (filas nuevas, omitidas, huella del fichero; sin datos personales) y
    `censo.exportar` (filtros usados y número de filas). Cada alta importada audita `hermano.crear`
    como el alta manual.
  - **Pantallas**: «Importar hermanos» (`/gestion/censo/importar`, botón en el censo para quien tiene
    `CENSO:EDITAR`) en tres pasos: descargar plantilla → elegir fichero y validar → informe con
    resumen, tabla de errores (fila, columna, motivo) y botón «Importar N hermanos» con confirmación.
    Botón «Exportar a Excel» en la lista del censo. Textos en `es.json`, móvil primero, estados de
    carga, vacío y error, mensajes de error por código traducible.
- No incluye:
  - Actualizar fichas existentes desde un fichero (D-S18-1).
  - Importar bajas ni historial de periodos (D-S18-2): se importan altas; el historial previo se
    puede completar a mano con los periodos de S16.
  - Dar acceso a la aplicación desde la importación (se hace desde la ficha).
  - Listados en PDF, etiquetas y exportación con filtros avanzados (S19).
  - Exportación RGPD de los datos de un solo hermano (épica de privacidad).
  - Importación de recibos o movimientos de tesorería.

## Diseño
- **Sin migración**: usa las tablas de S15–S17 y la auditoría existente.
- **Librería**: `org.dhatim:fastexcel` y `fastexcel-reader` 0.20.x (lectura y escritura en *streaming*,
  Apache 2.0, ligera; Apache POI es mucho más pesada). Antes de leer un `.xlsx` se revisa el ZIP con
  `java.util.zip`: máximo 50 MB descomprimidos y relación de compresión ≤ 100 (anti «zip bomb»); el
  tipo se decide por contenido (`DetectorTipo`: ZIP de Office o texto), no por la extensión.
- **Paquete** `censo.importacion` (el módulo `censo` no accede a tablas ajenas):
  - `LectorFicheroCenso` → filas crudas (`Map<columna, texto>` + número de fila) desde XLSX o CSV.
  - `ValidadorImportacion` (puro, probado sin BD): normaliza, convierte tipos, aplica las mismas
    restricciones que `DatosHermano` (Bean Validation sobre el record) y las reglas del fichero.
  - `ImportacionService`: cruza con el censo (número, huella de DNI, nombre normalizado), resuelve
    categorías y pagadores, y en la confirmación crea con `HermanoService`/`MandatosService` dentro de
    una transacción con `pg_advisory_xact_lock(hash(entidad))`.
  - `ExportacionCensoService` → escribe el `.xlsx` en *streaming* (celdas de texto, nunca fórmulas).
- **API** (todo sobre la entidad activa de la sesión):
  - `GET /api/censo/importacion/plantilla` → `CENSO:EDITAR` → `.xlsx`.
  - `POST /api/censo/importacion/validacion` (multipart `fichero`) → `CENSO:EDITAR` → `200`
    `InformeImportacion { huella, filas, nuevas, omitidas, errores: [{fila, columna, codigo, valor?}],
    vistaPrevia: [{fila, numero, nombre, resultado: NUEVA|YA_EN_CENSO|ERROR}] }`. El `valor` nunca
    incluye DNI ni IBAN.
  - `POST /api/censo/importacion` (multipart `fichero` + `huella`) → `CENSO:EDITAR` → `200`
    `{ creados, omitidos }`; `422 importacion_con_errores` con el informe; `409 fichero_distinto` si la
    huella no coincide; `409 importacion_en_curso` si hay otra en marcha.
  - `GET /api/censo/exportacion?buscar=&estado=&categoria=&orden=` → `CENSO:VER` → `.xlsx`.
  - Errores de fichero: `400 fichero_no_valido` (tipo, encabezado sin columnas obligatorias o con
    columnas desconocidas, CSV ilegible), `413 fichero_demasiado_grande`, `422 demasiadas_filas`,
    `422 fichero_vacio`. Límite de peticiones: 10 validaciones por minuto y usuario (`429`).
- **Códigos de error por fila** (traducidos en el frontend): `obligatorio`, `formato_fecha`,
  `fecha_futura`, `dni_no_valido`, `iban_no_valido`, `email_no_valido`, `texto_largo`, `sexo_no_valido`,
  `numero_no_valido`, `numero_de_otro_hermano`, `dni_de_otro_hermano`, `repetida_en_fichero`,
  `categoria_desconocida`, `categoria_inactiva`, `pagador_desconocido`, `pagador_no_valido`,
  `mandato_incompleto`, `mandato_sin_iban`, `referencia_no_valida`, `referencia_duplicada`.
- **Frontend**: `ImportacionService` (Angular) con subida `multipart`, componente `importar-censo`
  con pasos accesibles (`aria-live` para el resultado), tabla de errores paginada y botón de
  descarga de la plantilla; botón «Exportar a Excel» en `censo` que pasa los filtros actuales.

## Pruebas obligatorias
- `ValidadorImportacion` (unitaria): cada código de error; encabezados con tildes, mayúsculas y orden
  distinto; fechas en los tres formatos; CSV con `;` y `,`, UTF-8 con BOM y Windows-1252; fila vacía
  intermedia ignorada; repetidas en el fichero; pagador que es otra fila; cadena de pagadores en el
  fichero (error).
- Lectura segura: `.xlsx` con relación de compresión excesiva, fichero renombrado (`.exe` → `.xlsx`),
  `.xls` antiguo y más de 5.000 filas → rechazados sin leer todo.
- Integración (Testcontainers, PostgreSQL 18):
  - Un fichero con un error **no crea nada** y el informe señala fila y columna.
  - Importar el mismo fichero dos veces: la segunda da 0 nuevas y N ya en el censo (**idempotencia**).
  - Coincidencia por número, por DNI y por nombre + nacimiento; número de otra persona → error.
  - Alta con número sugerido en orden, categoría por defecto, pagador de otra fila, mandato vigente,
    primer periodo abierto y auditoría `censo.importar` sin datos personales.
  - Confirmación con huella distinta → 409; dos confirmaciones simultáneas → una crea y la otra omite
    todo o da 409 (nunca duplica).
  - Exportación: columnas esperadas, IBAN enmascarado, filtros aplicados, auditoría `censo.exportar`.
- Autorización: con `CENSO:VER` se exporta pero no se descarga la plantilla, ni se valida ni importa
  (403); sin `CENSO` nada (403). `PermisosPorEndpointIT` cubre los endpoints nuevos.
- **Acceso cruzado**: el usuario de A importa un fichero con números, DNI, pagadores y referencias de
  hermanos de B: no los ve como «ya en el censo», no los usa como pagador y la referencia de B no
  cuenta como duplicada; la exportación de A no contiene ningún hermano de B.
- Privacidad: ni DNI ni IBAN en logs, informe ni auditoría.
- Frontend: servicio y componente (validar, errores, confirmar, 422 con informe); e2e descargar
  plantilla → subir fichero con error → corregir → importar → exportar; axe sin errores.

## Amenazas (STRIDE breve)
- **Divulgación:** exportar datos de otra entidad → misma consulta filtrada por entidad que la lista y
  prueba de acceso cruzado; IBAN siempre enmascarado; exportación auditada.
- **Manipulación:** una importación que pisa fichas existentes → nunca actualiza (D-S18-1); solo
  `CENSO:EDITAR`; todo o nada.
- **Denegación:** ficheros enormes o «zip bomb» → límites de tamaño, filas, descompresión y
  peticiones; lectura en *streaming*.
- **Elevación / inyección:** fórmulas en celdas (`=HYPERLINK…`) → al leer se toma el valor como texto
  y al exportar solo se escriben celdas de texto o fecha, nunca fórmulas; XML externo desactivado en el
  lector.
- **Repudio:** importación y exportación auditadas con autor, fecha, huella y número de filas.

## Decisiones (pendientes de confirmar por el responsable)
- **D-S18-1 · Hermanos que ya existen:** se reconocen (número → DNI → nombre + nacimiento) y se
  **omiten**; la importación nunca modifica fichas. Alternativa: actualizar sus datos con los del
  fichero (más cómodo para corregir en bloque, pero arriesgado: un fichero viejo pisaría datos buenos).
- **D-S18-2 · Solo altas:** no se importan bajas ni historial de periodos; la antigüedad previa se
  ajusta en la ficha. Alternativa: columnas de fecha y motivo de baja.
- **D-S18-3 · Exportación con `CENSO:VER`:** incluye DNI y contacto (ya visibles en la ficha con ese
  permiso) e IBAN enmascarado; nunca el IBAN completo.
- **D-S18-4 · Límites:** 5 MB y 5.000 filas por fichero.

## Hecho cuando
Un fichero con errores no importa nada y explica cada error por fila y columna; importar el mismo
fichero dos veces no duplica hermanos; la plantilla se descarga y, rellenada, se importa sin errores;
la exportación respeta permisos, filtros y entidad y queda auditada; acceso cruzado probado; CI verde.
