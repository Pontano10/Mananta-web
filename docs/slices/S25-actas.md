# S25 · Actas

**Épica:** E5 · **Depende de:** S24 (y S10, S21, S19, S23) · **Estado:** pendiente

## Objetivo
Que Secretaría redacte en la aplicación el **acta** de cada junta o asamblea celebrada, partiendo de
los datos de su convocatoria, la **apruebe** (a partir de ahí es **inmutable**, también por API y en la
base de datos) y la **exporte a PDF** con el nombre y el logotipo de la entidad. Las actas aprobadas
forman el **libro de actas**, numerado y descargable por año.

## Leer antes
ESPECIFICACION §6 (Secretaría) · ARQUITECTURA §5 (permisos) · fichas S24 (`Convocatoria`, asistencia,
`CELEBRADA`, «reabrir mientras no tenga acta»), S21 (`SaneadorHtml`, `mn-editor-texto`,
`mn-texto-formato`), S19 (PDF con PDFBox y Helvetica, `TablaPdf`), S10 (logotipo) y S23 (`Almacen`).

## Alcance
- Incluye:
  - **Acta enlazada a su convocatoria:** se crea desde una convocatoria `CELEBRADA` (asistencia
    cerrada). **Una sola acta por convocatoria** (único en BD). Al crearla se rellena sola: título
    («Acta de {título de la convocatoria}»), y en el cuerpo un esqueleto editable con un apartado
    `h3` por cada punto del orden del día. Los datos de la reunión (tipo de acto, fecha, hora, lugar,
    primera o segunda convocatoria, presentes/convocados y quórum) **no se copian al texto**: se leen
    de la convocatoria y se congelan al aprobar (ver más abajo).
  - **Editor de texto enriquecido:** el de S21 (`mn-editor-texto`: párrafos, negrita, cursiva,
    subrayado, listas, subtítulos y enlaces), saneado en el servidor con `SaneadorHtml`. Cuerpo de
    hasta 200.000 caracteres de HTML. Guardado con control de versión (dos personas editando a la vez →
    `409 conflicto` con «Otra persona ha cambiado el acta; recarga»), y aviso al salir con cambios sin
    guardar.
  - **Asistentes en el acta:** casilla «Incluir la lista de asistentes» (activada por defecto): nombres
    de presentes y de excusados, por orden alfabético. Siempre figuran los totales.
  - **Estados:** `BORRADOR` → `APROBADA`. En borrador se edita y se puede **borrar**. Al **aprobar**
    (con confirmación «Una vez aprobada no se podrá modificar ni borrar») se indica la **fecha de
    aprobación** (por defecto hoy; no anterior a la reunión ni futura) y, opcional, «Aprobada en»
    (texto ≤ 200, p. ej. «Junta ordinaria de 12 de enero de 2027»). Entonces:
    - se asigna el **número** correlativo del libro: `n/AAAA`, correlativo por entidad y **año de la
      reunión**, en el orden en que se aprueban (bloqueo por entidad y año para que dos aprobaciones a
      la vez no repitan número);
    - se **congela** una foto de los datos de la reunión (tipo de acto, fecha y hora, lugar,
      convocatoria en la que se celebró, totales y, si procede, nombres de asistentes) y de la entidad
      (nombre, CIF, nombre del cargo de presidencia y secretaría según el tipo);
    - se genera el **PDF definitivo** y se guarda en el almacén (S3) con su huella SHA-256. Es el que
      se descarga desde entonces y el que S26 enviará por enlace seguro.
  - **Inmutable:** un acta aprobada no se edita, no se borra ni vuelve a borrador; la API responde
    `409 acta_aprobada`. Además, un **trigger** en PostgreSQL rechaza cualquier `UPDATE` o `DELETE` de
    un acta aprobada (defensa en profundidad, probada). La convocatoria con acta ya no se puede
    reabrir (`409 con_acta`) ni cancelar.
  - **Errores tras aprobar:** no se corrigen en el acta: se recogen en el acta siguiente (práctica
    habitual). Se puede añadir una **diligencia** al acta aprobada: nota breve (≤ 1.000 caracteres,
    texto sin formato) con fecha y autor, que se añade al final del PDF; las diligencias tampoco se
    editan ni se borran. Al añadir una se regenera el PDF guardado (nueva huella; la anterior queda en
    la auditoría).
  - **PDF** (PDFBox, Helvetica, A4): cabecera con logotipo (PNG o JPEG; si es WebP, solo el nombre) y
    nombre de la entidad; título «Acta n.º 3/2026» (o «BORRADOR» en diagonal si no está aprobada);
    bloque de datos de la reunión; orden del día; cuerpo con su formato (párrafos, negrita, cursiva,
    subrayado, listas y subtítulos; los enlaces como texto con su dirección); asistentes; espacio de
    **firmas** «El/La Secretario/a» y «V.º B.º El/La Presidente/a» (o «Cofrade Mayor» en cofradías);
    pie con «Aprobada el … · Página x de y». El PDF del borrador se genera al vuelo y no se guarda.
  - **Libro de actas** (`/gestion/secretaria/actas`): lista paginada con número, fecha de la reunión,
    tipo de acto, título y estado; filtro por año y estado; «Pendientes de acta»: convocatorias
    celebradas sin acta, con botón «Redactar acta». **Descargar el libro del año**: un PDF con portada
    (entidad, año, índice de actas con número, fecha y página) seguido de los PDF definitivos de las
    actas aprobadas de ese año, en orden de número.
  - Desde la convocatoria (S24): botón «Redactar acta» / «Ver acta» en su detalle.
  - Textos en `es.json`, terminología por tipo, WCAG 2.2 AA, móvil primero (en móvil se puede leer y
    aprobar; la redacción larga se espera en ordenador, pero el editor funciona en 360 px).
- No incluye:
  - Actas sin convocatoria (reuniones no convocadas en la aplicación): se puede añadir más adelante.
  - Firma electrónica o certificados de acuerdos.
  - Envío por correo o enlace seguro (S26) y acceso desde el portal del hermano (las actas son de
    Gestión; si se quieren difundir, S26).
  - Acuerdos estructurados (votaciones con resultados) o plantillas de acta configurables.
  - Adjuntos dentro del acta (los anexos van en Documentos, S23).

## Diseño
- **Migración** `V21__actas.sql`:
  - `acta` (`id`, `entidad_id`, `convocatoria_id` **único** → `convocatoria (entidad_id, id)`,
    `titulo` ≤ 200, `cuerpo` `text` (HTML saneado), `incluir_asistentes` bool, `estado`
    `BORRADOR | APROBADA`, `anio` `integer` (año de la reunión en Madrid), `numero` `integer` nulo,
    `aprobada_en` `date` nula, `aprobada_en_texto` ≤ 200, `datos_reunion` `jsonb` nulo (la foto
    congelada), `pdf_fichero` `varchar` nulo (clave en el almacén), `pdf_huella` `char(64)` nulo,
    auditoría de autor, `creado`, `actualizado`, `version`). Únicos `(entidad_id, anio, numero)` y
    `(entidad_id, convocatoria_id)`. Checks: aprobada ⇔ número, fecha, foto y PDF presentes. Índice
    `(entidad_id, anio DESC, numero DESC)`.
  - `acta_diligencia` (`id`, `entidad_id`, `acta_id`, `texto` ≤ 1.000, `creado_por`, `creado`).
  - **Triggers:** `acta_inmutable` (`BEFORE UPDATE OR DELETE` sobre `acta`: si `OLD.estado =
    'APROBADA'` lanza excepción, salvo el cambio de `pdf_fichero`, `pdf_huella`, `version` y
    `actualizado` al añadir una diligencia) y `acta_diligencia_inmutable` (rechaza `UPDATE`/`DELETE`).
- **Backend** (paquete `secretaria`): `Acta extends EntidadScoped`, `ActasService` (crear, guardar,
  aprobar, borrar, diligencia), `NumeracionActas` (`SELECT … FOR UPDATE` sobre la entidad y año, o
  `pg_advisory_xact_lock`), `PdfActa` (en `comun/pdf`, sin conocer el dominio: recibe un modelo con
  cabecera, bloques y HTML), `RenderHtmlPdf` (convierte el subconjunto de `SaneadorHtml` en líneas
  con estilos), `LibroActasService` (portada e índice + `PDFMergerUtility`). Lee la entidad (nombre,
  CIF, logotipo) por `EntidadService` y los nombres de cargos por la terminología de S11. Lee la
  convocatoria y la asistencia por `ConvocatoriasService`/`AsistenciaService` (mismo paquete).
- **API:**
  | Método y ruta | Permiso | Errores |
  |---|---|---|
  | `GET /api/secretaria/actas?anio=&estado=&pagina=` | `SECRETARIA:VER` | 422 |
  | `GET /api/secretaria/actas/pendientes` (convocatorias celebradas sin acta) | `SECRETARIA:VER` | — |
  | `GET /api/secretaria/actas/{id}` (con datos de reunión y diligencias) | `SECRETARIA:VER` | 404 |
  | `POST /api/secretaria/convocatorias/{id}/acta` | `SECRETARIA:EDITAR` | 404, 409 `estado_no_valido` (no celebrada) / `ya_tiene_acta` |
  | `PUT /api/secretaria/actas/{id}` (`titulo`, `cuerpo`, `incluirAsistentes`, `version`) | `SECRETARIA:EDITAR` | 404, 409 `acta_aprobada` / `conflicto`, 422 |
  | `POST …/{id}/aprobar` (`fecha`, `aprobadaEn`) | `SECRETARIA:EDITAR` | 404, 409 `acta_aprobada`, 422 (fecha, cuerpo vacío) |
  | `POST …/{id}/diligencias` | `SECRETARIA:EDITAR` | 404, 409 (no aprobada), 422 |
  | `DELETE …/{id}` | `SECRETARIA:EDITAR` | 404, 409 `acta_aprobada` |
  | `GET …/{id}/pdf` | `SECRETARIA:VER` | 404; 20/min por usuario (429) |
  | `GET /api/secretaria/actas/libro?anio=` | `SECRETARIA:VER` | 422; 5/min por entidad (429) |
  Escrituras respetan `SOLO_LECTURA`. Toda acta de otra entidad da **404** igual que una inexistente.
- **Auditoría:** `acta.crear`, `.editar` (sin el texto), `.aprobar` (número y huella), `.diligencia`
  (nueva huella), `.borrar`, `.descargar` (definitiva o borrador) y `acta.libro`.
- **Frontend:** `features/gestion/secretaria/actas` (libro con filtro y «pendientes de acta»,
  editor con datos de la reunión arriba en solo lectura, vista de acta aprobada con
  `mn-texto-formato`, diálogo de aprobar, diligencias, descargar PDF y libro con `mn-descarga`).
  Entrada de menú «Secretaría → Actas». En el detalle de la convocatoria, «Redactar acta» / «Ver acta».

## Pruebas obligatorias
- **El «hecho cuando»:** tras aprobar, `PUT`, `DELETE`, volver a aprobar o crear otra acta de la misma
  convocatoria → 409 y nada cambia; un `UPDATE`/`DELETE` directo por SQL sobre un acta aprobada falla
  (trigger), también sobre las diligencias.
- **Acceso cruzado entre entidades:** un usuario de A no lista, lee, edita, aprueba, borra ni
  descarga (PDF o libro) actas de B (404 / no aparecen); no crea acta de una convocatoria de B (404).
- Numeración: correlativa por año de la reunión; dos aprobaciones concurrentes → números distintos
  (hilos sobre PostgreSQL real); actas de otro año empiezan en 1; no se reutiliza un número.
- Estados y validaciones: acta de convocatoria no celebrada → 409; reabrir o cancelar convocatoria
  con acta → 409; fecha de aprobación futura o anterior a la reunión → 422; cuerpo saneado (sin
  `<script>`, `onerror`, `javascript:`); versión obsoleta → 409; `SOLO_LECTURA`.
- PDF: contiene número, nombre de la entidad, datos de la reunión, orden del día, texto del cuerpo
  y firmas con el cargo según el tipo (extracción de texto con PDFBox); borrador con la marca;
  logotipo PNG/JPEG y sin logotipo; la huella guardada coincide con el fichero; libro con portada e
  índice y las actas en orden.
- Autorización: con `SECRETARIA:VER` sin `EDITAR` no escribe; sin `VER` no lista.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- Migración (Testcontainers, PostgreSQL 18).
- Frontend: servicio, editor (guardar, conflicto, aviso de cambios), aprobar (confirmación, fecha),
  vista aprobada sin controles de edición, libro y pendientes; `rutas-protegidas`; e2e: convocatoria
  celebrada → redactar acta → aprobar → ya no hay botón de editar → descargar PDF, en 360 px. axe sin
  infracciones.

## Amenazas (STRIDE breve)
- **Manipulación:** alterar un acta aprobada → servicio + trigger en BD + PDF definitivo con huella
  auditada; HTML saneado en servidor y al pintar; el PDF no interpreta HTML libre (solo el subconjunto
  permitido).
- **Revelación / IDOR:** actas de otra entidad con id adivinado → filtro por entidad y 404 uniforme;
  el PDF se sirve a través del backend (sin URL prefirmada); sin datos personales en logs.
- **Repudio:** auditoría de aprobar (con huella), diligencias y descargas.
- **Denegación de servicio:** tamaño máximo del cuerpo; límites de PDF (20/min) y libro (5/min).
- **Elevación:** escribir exige `SECRETARIA:EDITAR`; la entidad sale de la sesión.

## Hecho cuando
- Un acta aprobada no se puede modificar ni borrar por la API ni por SQL directo (prueba automática).
- Secretaría redacta el acta de una convocatoria celebrada, la aprueba con número y descarga su PDF
  con el nombre y el logotipo de la entidad; el libro del año sale en un PDF con índice.
- CI verde con cobertura ≥ 85 %, textos en `es.json`, documentación y backlog al día.
