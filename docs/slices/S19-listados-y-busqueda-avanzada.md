# S19 · Listados y búsqueda avanzada

**Épica:** E3 · **Depende de:** S16 (y S15, S17, S18) · **Estado:** hecho

## Objetivo
Que Secretaría encuentre a un grupo concreto de hermanos (por ejemplo, «activos mayores de 65 con más
de 25 años de antigüedad») y lo saque **en Excel, en un listado PDF para imprimir o en etiquetas para
sobres**, quedando registrado quién lo sacó y con qué filtro.

## Leer antes
ESPECIFICACION §8 (censo) y §10 (RGPD) · fichas S16 (antigüedad, `CalculoAntiguedad`), S17
(categorías, pagador), S18 (exportación a Excel y su auditoría) · `HermanoService.listar` y
`paraExportar`, `HermanoRepository`, `ExportacionCensoService`, `UsuariosEntidadService.estadosDeAcceso`,
pantalla `censo` del frontend.

## Alcance
- Incluye:
  - **Filtros avanzados** del censo, combinables con los que ya hay (búsqueda, estado, categoría, orden):
    - **Antigüedad** en años, desde / hasta (a hoy para los activos; a la fecha de baja para las bajas,
      igual que muestra la ficha y según la regla de la entidad).
    - **Edad** en años, desde / hasta, a hoy en `Europe/Madrid`. Quien no tiene fecha de nacimiento
      no entra cuando se filtra por edad (la pantalla lo avisa).
    - **Acceso a la aplicación**: todos / con acceso (activo o bloqueado) / invitación pendiente / sin
      acceso.
  - Los filtros viven en la **URL** de la lista (se pueden guardar como marcador y volver atrás), con
    un panel «Más filtros» plegable, resumen de filtros activos con botón para quitar cada uno,
    «Limpiar filtros» y el número de resultados.
  - **Excel**: la exportación de S18 aplica también los filtros nuevos (mismas columnas, IBAN
    enmascarado).
  - **Listado PDF**: A4 con cabecera (nombre de la entidad, título editable, fecha y filtros en texto
    llano), tabla con las **columnas que se elijan** de una lista cerrada (número, nombre completo,
    DNI, fecha de nacimiento, edad, fecha de alta, antigüedad, estado, categoría, teléfono, correo,
    dirección completa, pagador, acceso), máximo 8; vertical hasta 5 columnas y apaisado a partir de 6.
    Pie con «Página X de Y». Columnas por defecto: número, nombre completo, fecha de alta, antigüedad.
  - **Etiquetas PDF** para sobres: hoja A4 de 3 × 8 etiquetas de 70 × 37 mm (D-S19-1) con nombre
    completo, dirección, código postal y localidad, y provincia. Se puede **empezar en la posición N**
    de la primera hoja (para aprovechar una hoja ya empezada). Los hermanos sin dirección no se
    imprimen y la pantalla dice cuántos son. Opción «Una etiqueta por familia» (D-S19-2), desactivada
    por defecto: quien tiene pagador no lleva etiqueta propia si su pagador está en el mismo listado.
  - **Auditoría** `censo.exportar` para los tres formatos con autor, `formato` (EXCEL, PDF,
    ETIQUETAS), todos los filtros (sin el texto buscado, como en S18: solo si había búsqueda), columnas
    elegidas y número de filas. Nunca datos personales.
  - **Pantallas**: en la lista del censo, menú «Exportar» con «Excel», «Listado PDF» y «Etiquetas»;
    estos dos van a la pantalla «Listados y etiquetas» (`/gestion/censo/listados`, con los filtros en la
    URL: columnas y título / posición inicial y familia) que avisa de cuántos hermanos saldrán. Textos en `es.json`, móvil primero, estados de carga, vacío y error.
- No incluye:
  - Filtros guardados con nombre o listados favoritos (los marcadores de la URL cubren lo básico).
  - Otros formatos de etiqueta o diseño libre del listado (D-S19-1).
  - Listados de tesorería (recibos, morosos) ni de secretaría: llegan con sus épicas y reutilizarán el
    generador de PDF.
  - Envío de cartas o correos a la selección (comunicaciones, épicas posteriores).
  - Filtros por mandato SEPA, sexo o localidad (se añaden si hacen falta; el diseño lo permite).

## Diseño
- **Sin migración.** Los filtros de edad y antigüedad se traducen a intervalos de fechas sobre
  `fecha_nacimiento` y `fecha_antiguedad` / `fecha_baja`; con censos de miles de fichas por entidad
  no hace falta índice nuevo.
- **Consulta única**: `FiltroCenso` (record con buscar, estado, categoría, antigüedad y edad
  mín./máx., acceso y orden) y una `Specification` JPA que sustituye a las tres consultas actuales
  de `HermanoRepository`; la lista paginada y las tres exportaciones usan la misma, siempre bajo el
  filtro común de entidad (ADR-0003).
- **Acceso** (módulo `acceso`, sin leer sus tablas desde `censo`): `UsuariosEntidadService` añade
  `hermanosConEstadoAcceso(EstadoAccesoHermano...)` → ids de la entidad activa; el filtro usa
  `h.id in (...)` o `not in`.
- **PDF**: **Apache PDFBox 3.0.x** (Apache 2.0) con la fuente estándar Helvetica (cubre tildes, ñ, ü,
  ¿ y ¡); un carácter que no admita se sustituye por «?» en vez de fallar (D-S19-3). Paquete
  `comun.pdf` con un `GeneradorTabla` y un `GeneradorEtiquetas` reutilizables por otras épicas; el
  texto se escribe como texto, nunca se interpreta.
- **Límites**: 5.000 filas por exportación (`422 demasiadas_filas`, «afina los filtros»); 10
  exportaciones por minuto y usuario (`429`).
- **API** (entidad activa de la sesión; filtros comunes `buscar, estado, categoria, orden,
  antiguedadDesde, antiguedadHasta, edadDesde, edadHasta, acceso`):
  - `GET /api/censo/hermanos?…` → `CENSO:VER` → lista paginada con los filtros nuevos.
  - `GET /api/censo/exportacion?…` → `CENSO:VER` → `.xlsx` (S18 ampliado).
  - `GET /api/censo/listado?…&columnas=NUMERO,NOMBRE,…&titulo=` → `CENSO:VER` → `application/pdf`,
    `listado-<aaaa-mm-dd>.pdf`.
  - `GET /api/censo/etiquetas?…&inicio=1&porFamilia=false` → `CENSO:VER` → `application/pdf`,
    `etiquetas-<aaaa-mm-dd>.pdf`.
  - `GET /api/censo/recuento?…&porFamilia=` → `CENSO:VER` → `{ total, sinDireccion, etiquetas, maximo }`
    para los avisos de la pantalla (sin detalles si pasan de 5.000).
  - Errores: `422 validacion` con el campo (desde > hasta, negativos o más de 120 años; columnas
    repetidas o más de 8; título de más de 100 caracteres; inicio fuera de 1–24; ningún hermano con
    dirección para etiquetas), `400` si una columna o un valor no existe, `422 demasiadas_filas`,
    `422 listado_vacio`, `429`.
- **Frontend**: `censo` lee y escribe los filtros en `queryParams` (`filtros-censo.ts`: URL ↔ filtros
  ↔ API); panel «Más filtros» plegable accesible (`fieldset`/`legend`, `aria-expanded`), resumen con
  «Quitar» por filtro; pantalla `listados-censo` con el recuento, las columnas y las opciones de
  etiquetas; descarga con el servicio `descarga` existente; `aria-live` con el número de resultados.

## Pruebas obligatorias
- Unitarias: traducción de edad y antigüedad a fechas (cumpleaños hoy, 29 de febrero, bajas, cada regla
  de antigüedad); validación de filtros y columnas; `GeneradorEtiquetas` (posición inicial, salto de
  hoja, por familia); `GeneradorTabla` (vertical/apaisado, varias páginas, «Página X de Y», carácter
  no admitido). Los PDF se comprueban leyendo su texto con PDFBox.
- Integración (Testcontainers, PostgreSQL 18): cada filtro solo y combinados; lista, Excel, PDF y
  etiquetas devuelven los mismos hermanos para el mismo filtro; filtro por acceso con membresías
  activas, bloqueadas, pendientes y sin acceso; auditoría con formato, filtros, columnas y filas sin
  datos personales; 5.001 filas → 422.
- Autorización: con `CENSO:VER` se listan y descargan los tres formatos; sin `CENSO` → 403.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- **Acceso cruzado**: con hermanos de B que cumplen el filtro, ni la lista, ni el recuento, ni el
  Excel, ni el PDF, ni las etiquetas de A los contienen; el filtro de acceso no cuenta membresías de
  B; «por familia» no omite a nadie por un pagador de B.
- Privacidad: el texto buscado, DNI e IBAN nunca en logs ni auditoría; el PDF no lleva IBAN.
- Frontend: servicio (parámetros), `filtros-censo` (URL ↔ formulario, chips, limpiar), diálogos
  (validación de columnas y posición, avisos); e2e: filtrar por edad y antigüedad → volver atrás
  conserva filtros → descargar Excel, listado y etiquetas; axe sin errores.

## Amenazas (STRIDE breve)
- **Divulgación:** listados de otra entidad → una sola `Specification` bajo el filtro común y prueba de
  acceso cruzado en los cuatro canales; el PDF no incluye IBAN y el DNI solo si se elige la columna.
- **Repudio:** cada exportación auditada con autor, formato, filtros, columnas y filas.
- **Denegación:** PDF enormes → 5.000 filas y 10 por minuto; generación en memoria acotada.
- **Manipulación / inyección:** título y datos se escriben como texto en el PDF y como celdas de
  texto en Excel (S18); columnas de una lista cerrada; parámetros validados.
- **Enumeración:** el recuento y los filtros solo existen dentro de la entidad activa y con `CENSO:VER`.

## Decisiones (confirmadas por el responsable el 2026-12-15)
- **D-S19-1 · Formato de etiquetas:** un solo formato, A4 de 3 × 8 de 70 × 37 mm (el más común en
  papelerías: APLI 01273 y equivalentes), con posición inicial. Alternativa: elegir entre varios
  formatos (más pantallas y pruebas).
- **D-S19-2 · Una etiqueta por familia:** opción desactivada por defecto que imprime solo al pagador
  cuando está en el listado. Alternativa: sin esa opción.
- **D-S19-3 · PDF con PDFBox y fuente estándar:** ligera y sin licencias problemáticas; cubre el
  español. Alternativa: incrustar una fuente TTF (más peso, caracteres de otros alfabetos).
- **D-S19-4 · Permiso:** todo con `CENSO:VER`, como la exportación de S18. Alternativa: exigir
  `CENSO:EDITAR` para descargar (más restrictivo, pero el dato ya se ve en pantalla con VER).

## Hecho cuando
Los filtros de antigüedad, edad y acceso funcionan solos y combinados y se conservan en la URL; el
mismo filtro da los mismos hermanos en la lista, el Excel, el listado PDF y las etiquetas; cada
exportación queda auditada con quién la hizo, el formato y el filtro usado; acceso cruzado probado;
CI verde.
