# S21 · Tablón de anuncios

**Épica:** E4 · **Depende de:** S14, S07 (y S13, S15, S20) · **Estado:** hecho

## Objetivo
Que Secretaría (o quien tenga `TABLON:EDITAR`) publique **anuncios** con texto con formato y
adjuntos, dirigidos a **todos** o a **una selección**, con caducidad opcional y aviso por correo
opcional; y que cada hermano los vea en su portal. Un anuncio dirigido a una selección **no lo ve
nadie más**.

## Leer antes
ESPECIFICACION §5 (portal: tablón) y §6 (publica Secretaría, aviso opcional) · ARQUITECTURA §5
(permisos) y §6 (ficheros y outbox) · fichas S07 (`ServicioFicheros`, `PoliticaFicheros`,
`ServicioCorreo`), S13 (membresías y perfiles), S14 (`@RequierePermiso`, `@SoloSesion`), S20 (portal,
«quién soy» desde la sesión, `MembresiaService.hermanoDeSesion()`, `UsuarioService.contacto()`).

## Alcance
- Incluye:
  - **Anuncio:** título (≤ 150), cuerpo con **formato básico** (párrafos, negrita, cursiva, subrayado,
    listas, títulos de nivel 3 y enlaces `https`/`mailto`; ≤ 20.000 caracteres de HTML), fecha de
    **caducidad** opcional (día, `Europe/Madrid`: visible hasta el final de ese día) y hasta **5
    adjuntos** (PDF, PNG, JPEG, WebP, DOCX, XLSX; 10 MB cada uno).
  - **Estados:** `BORRADOR` → `PUBLICADO` → `RETIRADO`. «Caducado» no es un estado: se calcula con la
    fecha. Un borrador se puede borrar; uno publicado solo se retira (queda en Gestión para consulta).
    Se puede corregir un anuncio publicado (no reenvía el aviso) y volver a publicar uno retirado.
  - **Destinatarios:** `TODOS` o `SELECCION`. Una selección combina **perfiles/cargos** (p. ej. «Junta
    de gobierno», «Tesorería») y **hermanos concretos**. Los perfiles se resuelven **al consultar**:
    quien entra en un cargo después de publicar también lo ve. Al menos un destinatario en `SELECCION`.
  - **Quién ve un anuncio en el portal:** publicado, no caducado y (`TODOS` o mi ficha está en la
    lista o alguno de los perfiles de mi membresía activa está en la lista). Todo sale de la sesión.
  - **Aviso por correo** opcional al publicar (casilla, apagada por defecto): un correo por dirección
    distinta, con el título, el texto sin formato (recortado a 1.000 caracteres) y un enlace al
    anuncio en el portal; sin adjuntos. Va por el **outbox** en la misma transacción. Se envía **una
    sola vez** por anuncio: republicar o corregir no reenvía.
    - Direcciones: hermanos activos destinatarios con correo en su ficha; para los perfiles, las
      personas con membresía activa en ese perfil (correo de su ficha y, si no tienen ficha o correo,
      el de su cuenta). Con `TODOS`, todos los hermanos activos con correo.
  - **Gestión** (`/gestion/tablon`): lista paginada con filtro por estado (borradores, publicados
    vigentes, caducados, retirados), editor, vista previa, publicar con confirmación (dice cuántas
    personas lo verán y cuántos correos saldrán), retirar y borrar borradores con confirmación.
  - **Portal** (`/portal/tablon` y `/portal/tablon/{id}`): lista de mis anuncios vigentes, más
    recientes primero, paginada; detalle con adjuntos descargables. Tarjeta **«Últimos anuncios»** (3)
    en el inicio del portal (S20 la dejó prevista).
  - **Editor propio y ligero** de texto con formato (barra con negrita, cursiva, subrayado, listas,
    título y enlace), accesible por teclado, reutilizable para las actas (S25). Sin librería externa
    (el bundle inicial ya pasa del presupuesto).
  - Textos en `es.json`, terminología por tipo de entidad, adaptable a móvil (360 px), WCAG 2.2 AA.
- No incluye:
  - Publicación programada, anuncios fijados/destacados, comentarios, confirmación de lectura ni
    estadísticas de quién lo leyó (minimización RGPD).
  - Imágenes incrustadas en el texto (las imágenes van como adjunto).
  - Selección por categoría de cuota o por filtros del censo (se puede añadir más adelante).
  - Notificaciones *push* de la PWA.

## Diseño
- **Migración** `V17__tablon_anuncios.sql`:
  - `anuncio` (`id`, `entidad_id`, `titulo`, `cuerpo_html` saneado, `destino` `TODOS | SELECCION`,
    `estado` `BORRADOR | PUBLICADO | RETIRADO`, `caduca_el` `date` nulo, `publicado_en`,
    `aviso_enviado_en` `timestamptz` nulos, `creado_por`, `actualizado_por` → `usuario`, `creado`,
    `actualizado`, `version`). Índice `(entidad_id, estado, publicado_en DESC)`.
  - `anuncio_destinatario` (`anuncio_id`, `perfil_id` → `perfil ON DELETE CASCADE` **o**
    `hermano_id` → `hermano`, `entidad_id`), con claves compuestas por entidad, únicos parciales e
    índice por destinatario (una tabla en lugar de dos, ver `decisiones-por-defecto.md`).
  - `anuncio_adjunto` (`anuncio_id`, `fichero_id` → `fichero`, `entidad_id`, `orden`).
- **Backend** (paquete `tablon`): `Anuncio extends EntidadScoped`, `AnunciosService` (gestión),
  `TablonPortalService` (vista del hermano), `SaneadorHtml` con **OWASP Java HTML Sanitizer** (lista
  blanca de etiquetas y atributos; enlaces con `rel="noopener noreferrer nofollow"` y
  `target="_blank"`). El HTML se sanea **al guardar** y el frontend lo pinta con `[innerHTML]` (que
  Angular vuelve a sanear). Pide datos a `censo` y `acceso` por sus servicios (ArchUnit): perfiles y
  hermano de mi sesión, hermanos activos y correos de destinatarios. Política de ficheros
  `tablon` (10 MB, tipos de arriba).
- **API:**
  | Método y ruta | Permiso | Errores |
  |---|---|---|
  | `GET /api/tablon/anuncios?estado=&pagina=` · `GET …/{id}` | `TABLON:VER` | 404 |
  | `POST /api/tablon/anuncios` · `PUT …/{id}` | `TABLON:EDITAR` | 404, 422 `validacion` (título, cuerpo vacío o largo, caducidad pasada, selección vacía, perfil/hermano de otra entidad o de baja) |
  | `DELETE /api/tablon/anuncios/{id}` (solo borrador) | `TABLON:EDITAR` | 404, 409 `anuncio_publicado` |
  | `POST …/{id}/publicar` `{avisar}` · `POST …/{id}/retirar` | `TABLON:EDITAR` | 404, 409 `estado_no_valido`, 422 `caducado` |
  | `GET …/{id}/alcance` (cuántos lo verán y cuántos correos) | `TABLON:EDITAR` | 404 |
  | `POST …/{id}/adjuntos` (multipart) · `DELETE …/{id}/adjuntos/{ficheroId}` | `TABLON:EDITAR` | 404, 409 `max_adjuntos`, 413, 415 |
  | `GET /api/tablon/anuncios/{id}/adjuntos/{ficheroId}` | `TABLON:VER` | 404 |
  | `GET /api/tablon/destinatarios/perfiles` · `GET …/hermanos?buscar=` | `TABLON:EDITAR` | 422 |
  | `GET /api/portal/tablon?pagina=` · `GET /api/portal/tablon/{id}` | `@SoloSesion` | 409 `sin_entidad_activa`, 404 |
  | `GET /api/portal/tablon/{id}/adjuntos/{ficheroId}` | `@SoloSesion` | 404 |
  Escrituras respetan `SOLO_LECTURA`. En el portal, un anuncio que no me corresponde, caducado,
  retirado, borrador o de otra entidad da el **mismo 404** (sin enumeración). Publicar dos veces a la
  vez → la segunda da `409 estado_no_valido` (bloqueo optimista) y no duplica correos.
- **Auditoría:** `anuncio.crear`, `anuncio.editar`, `anuncio.publicar` (con nº de destinatarios y si
  hubo aviso), `anuncio.retirar`, `anuncio.borrar`. Las lecturas del portal no se auditan.
- **Frontend:** `features/gestion/tablon` (lista, editor con selector de perfiles y buscador de
  hermanos, vista previa, confirmaciones), `features/portal/tablon` (lista y detalle), tarjeta en
  `portal-inicio`, componente compartido `editor-texto` y entrada de menú «Tablón» en Gestión y
  Portal. Estados vacío/carga/error.

## Pruebas obligatorias
- **El «hecho cuando»:** anuncio a una selección (un perfil + un hermano) → lo ven quien tiene el
  perfil y ese hermano; **no** lo ve otro hermano de la entidad (lista y detalle por id → 404), ni
  aunque adivine el id del adjunto. Al dar el perfil a otra persona, pasa a verlo; al quitárselo, deja
  de verlo.
- **Acceso cruzado entre entidades:** con membresía en A y B, el portal de A no muestra anuncios de B;
  un usuario de A no lee, edita, publica, retira, borra ni descarga adjuntos de anuncios de B (404);
  no puede añadir a la selección un perfil o hermano de B (422).
- Caducidad: visible el día de caducidad hasta las 23:59 de Madrid y no después; retirado y borrador
  no se ven en el portal.
- **Aviso:** con `avisar` se encolan en el outbox tantos correos como direcciones distintas (sin
  duplicar a quien está por perfil y por ficha); sin `avisar`, ninguno; republicar o corregir no
  encola más; publicación simultánea → un solo lote.
- **Saneado:** `<script>`, `onerror`, `javascript:`, `style` e `iframe` desaparecen; lo permitido se
  conserva (pruebas de tabla de casos).
- Validaciones y adjuntos (máximo 5, tipo por contenido, tamaño), borrar solo borradores,
  `SOLO_LECTURA` → 409.
- Autorización: sin `TABLON:VER` no lista en Gestión; con `VER` sin `EDITAR` no escribe.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- Migración (Testcontainers, PostgreSQL 18).
- Frontend: servicios, editor (barra y teclado), formulario, portal; `rutas-protegidas`; e2e:
  Secretaría publica a una selección con aviso → el destinatario lo ve y otro hermano no; correo en
  Mailpit no se comprueba en e2e (se prueba en el backend). axe sin infracciones.

## Amenazas (STRIDE breve)
- **Revelación / IDOR:** ver anuncios ajenos cambiando el id → la visibilidad se evalúa en la consulta
  con datos de la sesión; 404 uniforme; adjuntos con la misma comprobación que su anuncio.
- **Manipulación (XSS almacenado):** HTML malicioso en el cuerpo → saneado en el servidor con lista
  blanca y Angular vuelve a sanear; en el correo solo va texto sin formato y el título escapado.
- **Suplantación:** el correo sale del buzón común con el nombre de la entidad (S07), nunca con la
  dirección del autor.
- **Repudio:** auditoría de crear, editar, publicar, retirar y borrar.
- **Denegación de servicio / abuso de correo:** el aviso se envía una sola vez por anuncio, por lotes
  del outbox; cuerpo y adjuntos acotados.
- **Elevación:** escribir exige `TABLON:EDITAR`; el portal exige membresía activa en la entidad
  activa; destinatarios solo de la propia entidad.

## Hecho cuando
- Un anuncio dirigido a una selección no lo ve nadie más (prueba automática, también entre entidades).
- El aviso por correo sale por el outbox y una sola vez.
- CI verde con cobertura ≥ 85 %, textos en `es.json`, documentación y backlog al día.
