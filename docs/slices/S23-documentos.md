# S23 · Documentos

**Épica:** E4 · **Depende de:** S07, S14 (y S13, S20, S21) · **Estado:** hecho

## Objetivo
Que Secretaría (o quien tenga `DOCUMENTOS:EDITAR`) mantenga la **biblioteca de documentos** de la
entidad (estatutos, reglamentos, memorias, impresos…) ordenada en **carpetas**, con **versiones**, y
decida quién la ve en el portal: **nadie** (solo Gestión), **los cargos**, **todos** o **una
selección**. Cada hermano ve y descarga en su portal lo que le corresponde. **Toda descarga comprueba
permisos y queda auditada.**

## Leer antes
ESPECIFICACION §5 (portal: documentos) y §6 (Secretaría: documentos en carpetas) · ARQUITECTURA §5
(permisos) y §6 (ficheros) · fichas S07 (`ServicioFicheros`, `PoliticaFicheros`, `DescargaFichero`),
S14 (`@RequierePermiso`, `@SoloSesion`), S20 (portal, «quién soy» desde la sesión), S21 (destinatarios
por perfiles + hermanos evaluados al consultar) y S22 («con cargo» = algún perfil distinto de Hermano).

## Alcance
- Incluye:
  - **Carpetas:** nombre (≤ 100, único entre hermanas, sin distinguir mayúsculas), anidables hasta
    **3 niveles**. Crear, renombrar, mover y borrar (solo vacía: `409 carpeta_no_vacia`). Los
    documentos pueden estar también en la raíz.
  - **Documento:** título (≤ 150), descripción en texto sin formato (≤ 1.000, opcional), carpeta y
    **visibilidad**:
    - `INTERNO` (por defecto): solo en Gestión, para quien tenga `DOCUMENTOS:VER`. No sale en el portal.
    - `SOLO_CARGOS`: en el portal, quien tenga algún perfil distinto de Hermano (como S22).
    - `TODOS`: en el portal, cualquier persona con membresía activa.
    - `SELECCION`: perfiles/cargos y hermanos concretos (como el tablón), evaluado **al consultar**.
    Cambiar la visibilidad de `INTERNO` a otra es **publicar** en el portal (con confirmación que dice
    cuántas personas lo verán); volver a `INTERNO` es retirarlo.
  - **Versiones:** cada documento tiene una o más versiones (fichero + nota opcional ≤ 200 + quién y
    cuándo). Subir una nueva la hace **vigente**; el portal solo ve y descarga la vigente; Gestión ve
    el historial y descarga cualquiera. Máximo **20 versiones** por documento (`409 max_versiones`;
    se puede borrar una versión antigua, nunca la vigente ni la única).
  - **Ficheros:** PDF, DOCX, XLSX, PNG, JPEG y WebP, **20 MB** cada uno, tipo comprobado por contenido
    (política `documentos` de S07).
  - **Descarga auditada:** cada descarga (Gestión o portal) registra `documento.descargar` con documento,
    versión, usuario y si fue desde el portal. Un documento que no me corresponde da el **mismo 404**
    que uno inexistente. La descarga pasa por el backend (`DescargaFichero.comoAdjunto`), sin URL
    prefirmada, para poder auditar cada una.
  - **Gestión** (`/gestion/documentos`): navegación por carpetas con migas de pan, búsqueda por título
    en toda la biblioteca, crear/renombrar/mover/borrar carpetas, subir documento (formulario + fichero),
    editar datos y visibilidad, subir nueva versión, historial, mover y borrar documento (con
    confirmación; borra también sus ficheros).
  - **Portal** (`/portal/documentos`): mis documentos por carpetas (solo las carpetas que contienen
    algo visible para mí, con su ruta), búsqueda por título y descarga. Tarjeta **«Documentos
    recientes»** (3, publicados o actualizados en los últimos 30 días) en el inicio del portal.
  - Textos en `es.json`, terminología por tipo de entidad, adaptable a móvil (360 px), WCAG 2.2 AA.
- No incluye:
  - Envío de documentos por correo con enlace seguro (S26) ni actas (S25): el modelo queda preparado
    para que S26 referencie documento y versión.
  - Visibilidad por carpeta (se hereda nada: la visibilidad es de cada documento).
  - Vista previa en el navegador, edición en línea, OCR o búsqueda dentro del contenido.
  - Cuota de almacenamiento por entidad (va con la suscripción, E9).
  - Estadísticas de lectura para Gestión (la auditoría existe, pero no hay pantalla; minimización RGPD).

## Diseño
- **Migración** `V19__documentos.sql`:
  - `documento_carpeta` (`id`, `entidad_id`, `padre_id` nulo → misma tabla con clave compuesta por
    entidad y `ON DELETE RESTRICT`, `nombre`, `nivel` 1–3, `creado`, `actualizado`, `version`). Único
    `(entidad_id, coalesce(padre_id, nulo), lower(nombre))`.
  - `documento` (`id`, `entidad_id`, `carpeta_id` nulo → `documento_carpeta` `RESTRICT`, `titulo`,
    `descripcion`, `visibilidad` `INTERNO | SOLO_CARGOS | TODOS | SELECCION`, `publicado_en`
    `timestamptz` nulo, `version_vigente_id`, `creado_por`, `actualizado_por` → `usuario`, `creado`,
    `actualizado`, `version`). Índices `(entidad_id, carpeta_id)` y `(entidad_id, visibilidad)`.
  - `documento_version` (`id`, `entidad_id`, `documento_id` `ON DELETE CASCADE`, `numero`,
    `fichero_id` → `fichero`, `nota`, `subido_por`, `subido`). Único `(documento_id, numero)`.
  - `documento_destinatario` (`documento_id`, `perfil_id` **o** `hermano_id`, `entidad_id`), igual que
    `anuncio_destinatario`.
- **Backend** (paquete `documentos`): `Carpeta`, `Documento`, `DocumentoVersion` extienden
  `EntidadScoped`; `CarpetasService`, `DocumentosService` (gestión), `DocumentosPortalService` (vista
  del hermano). Perfiles y hermano de la sesión por los servicios de `acceso` y `censo` (ArchUnit).
  Política de ficheros `documentos` (20 MB). Al borrar documento o versión, los ficheros se borran
  tras el *commit* (`ServicioFicheros.borrar`).
- **API:**
  | Método y ruta | Permiso | Errores |
  |---|---|---|
  | `GET /api/documentos/carpetas` (árbol) | `DOCUMENTOS:VER` | — |
  | `POST /api/documentos/carpetas` · `PUT …/{id}` (renombrar/mover) · `DELETE …/{id}` | `DOCUMENTOS:EDITAR` | 404, 409 `conflicto_version`, 409 `carpeta_no_vacia`, 409 `nombre_repetido`, 422 `validacion` (nivel > 3, ciclo, padre de otra entidad) |
  | `GET /api/documentos?carpeta=&buscar=&pagina=` · `GET /api/documentos/{id}` (con versiones) | `DOCUMENTOS:VER` | 404 |
  | `POST /api/documentos` (multipart: datos + fichero) · `PUT …/{id}` | `DOCUMENTOS:EDITAR` | 404, 409 `conflicto_version`, 413, 415, 422 `validacion` (título, selección vacía, perfil/hermano/carpeta de otra entidad) |
  | `POST /api/documentos/alcance` (cuántos lo verían con esa visibilidad; ver decisiones) | `DOCUMENTOS:EDITAR` | 422 |
  | `POST …/{id}/versiones` (multipart) · `DELETE …/{id}/versiones/{versionId}` | `DOCUMENTOS:EDITAR` | 404, 409 `max_versiones`, 409 `version_vigente`, 413, 415 |
  | `DELETE /api/documentos/{id}` | `DOCUMENTOS:EDITAR` | 404 |
  | `GET /api/documentos/{id}/versiones/{versionId}/descarga` | `DOCUMENTOS:VER` | 404 |
  | `GET /api/portal/documentos?carpeta=&buscar=&pagina=` · `GET …/carpetas` | `@SoloSesion` | 409 `sin_entidad_activa` |
  | `GET /api/portal/documentos/{id}/descarga` (vigente) · `GET /api/portal/documentos/recientes` | `@SoloSesion` | 409 `sin_entidad_activa`, 404 |
  Escrituras respetan `SOLO_LECTURA`. Descargas limitadas a 60 por minuto y usuario (`429`).
- **Auditoría:** `carpeta.crear|editar|borrar`, `documento.crear|editar|publicar|retirar|borrar`,
  `documento.version_subir|version_borrar` y **`documento.descargar`** (documento, versión, origen
  gestión/portal). Sin el nombre del fichero ni datos personales en el detalle.
- **Frontend:** `features/gestion/documentos` (explorador de carpetas, formulario con selector de
  destinatarios reutilizado del tablón, historial de versiones, confirmaciones),
  `features/portal/documentos` (lista por carpetas y descarga), tarjeta en `portal-inicio` y entrada de
  menú «Documentos» en Gestión y Portal. Estados vacío/carga/error.

## Pruebas obligatorias
- **El «hecho cuando»:** cada descarga (Gestión y portal) comprueba permisos y deja un registro
  `documento.descargar`; un hermano no descarga un documento `INTERNO`, `SOLO_CARGOS` sin cargo o de
  una selección en la que no está (404, sin registro), ni una versión antigua desde el portal.
- **Acceso cruzado entre entidades:** con membresía en A y B, el portal de A no lista ni descarga
  documentos de B; un usuario de A no lee, edita, versiona, mueve, borra ni descarga documentos o
  carpetas de B (404) ni usa carpeta, perfil o hermano de B (422).
- Visibilidad evaluada al consultar: al dar o quitar un perfil cambia lo que ve.
- Carpetas: tope de 3 niveles, sin ciclos al mover, nombre duplicado, borrar no vacía → 409.
- Versiones: la nueva pasa a vigente, tope de 20, no se borra la vigente ni la única; ficheros
  borrados al borrar el documento.
- Ficheros: tipo por contenido, tamaño (413), extensión que no coincide (415/422 según S07).
- Validaciones, concurrencia optimista, `SOLO_LECTURA` → 409, límite de descargas → 429.
- Autorización: sin `DOCUMENTOS:VER` no lista en Gestión; con `VER` sin `EDITAR` no escribe.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- Migración (Testcontainers, PostgreSQL 18).
- Frontend: servicios, explorador de carpetas, formulario, portal; `rutas-protegidas`; e2e:
  Secretaría crea carpeta, sube un documento `INTERNO` y otro `TODOS` → un hermano ve y descarga solo
  el segundo; 360 px; axe sin infracciones.

## Amenazas (STRIDE breve)
- **Revelación / IDOR:** descargar cambiando ids de documento o versión → visibilidad en la consulta
  con datos de la sesión, la versión debe pertenecer al documento y el portal solo sirve la vigente;
  404 uniforme. Bucket privado, sin URL prefirmada.
- **Manipulación:** ficheros con contenido activo (HTML, SVG, ejecutables) rechazados por contenido;
  descarga como adjunto con `nosniff` y CSP `sandbox`; textos sin HTML.
- **Repudio:** auditoría de escrituras y de cada descarga.
- **Denegación de servicio:** 20 MB por fichero, 20 versiones, límite de descargas por minuto.
- **Elevación:** escribir exige `DOCUMENTOS:EDITAR`; el portal exige membresía activa en la entidad
  activa y nunca acepta la entidad ni los perfiles del navegador.

## Hecho cuando
- La descarga comprueba permisos y queda auditada (prueba automática, también entre entidades).
- Carpetas, versiones y publicación en el portal funcionan en Gestión y Portal y se usan en móvil.
- CI verde con cobertura ≥ 85 %, textos en `es.json`, documentación y backlog al día.
