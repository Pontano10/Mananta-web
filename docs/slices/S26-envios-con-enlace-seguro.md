# S26 · Envíos con enlace seguro

**Épica:** E5 · **Depende de:** S23, S25 (y S21, S24, S07) · **Estado:** pendiente

## Objetivo
Que Secretaría pueda **enviar por correo actas aprobadas y documentos** a hermanos seleccionados sin
adjuntar el fichero: cada destinatario recibe un **enlace personal con caducidad** que abre una página
sencilla para descargarlos, sin entrar en la aplicación. Queda **registro** de a quién se envió, cuándo,
y de cada acceso; cualquier enlace se puede **revocar**. Cierra la épica E5.

## Leer antes
ESPECIFICACION §6 (Secretaría: envíos) · ARQUITECTURA §5 (permisos, `@SinSesion`), §6 («Enlaces de
envío», correo y outbox, `MANANTA_URL_PUBLICA`), §7 (auditoría) · fichas S21 y S24 (destinatarios por
perfil o hermano, `ContactosCensoService`, `MembresiaService.personasConPerfiles`, registro de envíos
con huella del correo), S23 (`documento_version`, descarga por el backend, límite por minuto) y S25
(PDF definitivo del acta y diligencias).

## Alcance
- Incluye:
  - **Qué se envía:** de 1 a 10 elementos por envío, mezclando:
    - **actas `APROBADA`** (nunca borradores): se sirve el PDF definitivo **vigente al abrir el
      enlace** (si después se añade una diligencia, el destinatario ve el acta con ella);
    - **documentos** de S23: se fija la **versión vigente en el momento del envío** (lo que se envió es
      lo que se descarga, aunque luego se suba otra versión). Si el documento se borra, ese elemento
      aparece como «Ya no está disponible».
  - **A quién:** como el tablón y las convocatorias: todos los hermanos activos, perfiles y/o hermanos
    concretos. Solo a hermanos **activos con correo** en su ficha; antes de enviar se muestra el alcance
    («Llegará a 42 hermanos; 3 no tienen correo») con la lista de los que no tienen correo. **No** se
    admiten direcciones externas al censo.
  - **Asunto** (≤ 150, por defecto «{Entidad} te envía documentación») y **mensaje** opcional (texto
    sin formato ≤ 2.000).
  - **Caducidad:** en días, de 1 a 90, **30 por defecto**. El enlace vale hasta el final de ese día
    (hora de Madrid).
  - **Un enlace por destinatario:** token aleatorio de **256 bits** (`SecureRandom`, Base64url, 43
    caracteres). En la base de datos solo se guarda su **SHA-256**; el token no se registra en logs ni
    en la auditoría. Va en el correo como `MANANTA_URL_PUBLICA/enlace#<token>` (en el **fragmento**, así
    no viaja en la petición de la página, ni en el `Referer`, ni en los logs del proxy).
  - **Página pública** `/enlace` (fuera de Gestión y del portal, sin sesión): nombre y logotipo de la
    entidad, saludo, mensaje, lista de elementos con «Descargar» y «Este enlace caduca el …». Móvil
    primero, letra grande, sin menú. La SPA envía el token en el cuerpo de un `POST`.
  - **Inexistente, caducado, revocado, de un hermano dado de baja o de una entidad no activa:** la
    **misma respuesta** `404 enlace_no_disponible`, con el mismo cuerpo y sin diferencia de tiempo
    apreciable (siempre se busca por hash). La página dice: «Este enlace no está disponible. Puede que
    haya caducado. Pide a tu {cuartel/casa hermandad} que te lo vuelva a enviar.»
  - **Registro de envíos** (`/gestion/secretaria/envios`): lista paginada (fecha, asunto, elementos,
    destinatarios, quién lo envió, caducidad) y detalle con, por destinatario: número y nombre, estado
    del correo (pendiente/enviado/fallido), primer y último acceso, número de descargas y si está
    revocado.
  - **Revocar:** un destinatario o el envío entero (confirmación). Es definitivo.
  - **Reenviar** a un destinatario: revoca su enlace anterior y le envía uno nuevo con la misma
    caducidad del envío (si ya caducó, nueva caducidad desde hoy con los días del envío).
  - **Accesos:** cada consulta de la página y cada descarga queda en `envio_acceso` (instante, tipo y
    elemento; sin IP) y en la auditoría (`envio.consultar`, `envio.descargar`, con IP como el resto).
  - **Límites de abuso** (sin estado en memoria, en PostgreSQL): 30 peticiones por minuto e IP en los
    endpoints públicos (también las fallidas) y 20 descargas por minuto y enlace → `429`.
  - Botones de acceso directo: «Enviar por enlace» en el detalle de un acta aprobada y de un documento
    (abre el formulario con ese elemento ya elegido).
  - Correo con plantilla `envio` (texto y HTML con la marca de la entidad, por el outbox de S07): un
    correo por dirección distinta (si dos hermanos comparten correo, reciben cada uno su enlace en su
    correo). Sin adjuntos.
  - Textos en `es.json` y `i18n`, terminología por tipo, WCAG 2.2 AA.
- No incluye:
  - Enviar a direcciones de fuera del censo o a usuarios sin ficha.
  - Contraseña o segundo factor para abrir el enlace; límite de número de descargas por enlace.
  - Prolongar la caducidad de un envío ya hecho (se reenvía).
  - Enviar anuncios, convocatorias o recibos por este medio (tienen su propio correo).
  - Ver los envíos recibidos desde el portal del hermano.

## Diseño
- **Migración** `V22__envios.sql` (módulo `secretaria`):
  - `envio` (`id` propuesto por el cliente para idempotencia, `entidad_id`, `asunto`, `mensaje`,
    `dias_validez` 1–90, `caduca_el` `date`, `revocado_en`, `creado_por`, `creado_en`).
  - `envio_elemento` (`envio_id`, `orden`, `tipo` `ACTA | DOCUMENTO`, `acta_id` →
    `acta (entidad_id, id)` **o** `documento_id` + `documento_version_id` →
    `documento_version (entidad_id, id)` con `ON DELETE SET NULL` para el borrado del documento;
    `titulo` copiado al enviar). `CHECK` de que va uno u otro.
  - `envio_destinatario` (`id`, `entidad_id`, `envio_id`, `hermano_id` → `hermano (entidad_id, id)`,
    `numero` y `nombre` copiados, `email_huella`, `token_hash` `bytea` **único**, `correo_id`,
    `revocado_en`, `reemplazado_por`, `primer_acceso`, `ultimo_acceso`, `descargas`), índice por
    `envio_id`.
  - `envio_acceso` (`entidad_id`, `destinatario_id`, `instante`, `tipo` `CONSULTA | DESCARGA`,
    `elemento_orden` nulo), índice por destinatario.
  - `limite_ventana` en `comun` (`clave`, `ventana`, `cuenta`; PK `(clave, ventana)`), con
    `INSERT … ON CONFLICT DO UPDATE … RETURNING cuenta`; la clave de IP es un HMAC (nunca la IP en
    claro) y una tarea purga ventanas de más de 1 hora. Lo usa `comun.seguridad.LimitadorPeticiones`.
- **Dominio** (`secretaria`): `EnviosService` (crear, alcance, revocar, reenviar, registro) y
  `EnlacesPublicosService` (resolver token → envío y destinatario, abrir el fichero). La resolución
  busca por `token_hash` **fuera** del filtro de entidad (`ContextoEntidad.ejecutarComoPlataforma`
  con motivo «enlace de envío») y, encontrado, sigue dentro de `ContextoEntidad.ejecutarPara(entidad)`
  para que todo lo demás pase por el filtro común. Las actas las da `ActasService` (PDF vigente) y los
  documentos un método nuevo de `DocumentosService` (abrir una versión concreta por id), sin tocar sus
  tablas.
- **API** (Gestión):
  - `POST /api/secretaria/envios/alcance` — `SECRETARIA:EDITAR` — cuántos destinatarios y quién no
    tiene correo.
  - `POST /api/secretaria/envios` — `SECRETARIA:EDITAR` (con documentos, además `DOCUMENTOS:VER`) —
    `201`; repetir el mismo `id` devuelve el envío ya creado. Errores: `422 validacion`
    (sin elementos, > 10, días fuera de rango, sin destinatarios con correo), `422 acta_no_aprobada`,
    `404 no_encontrado` (acta o documento de otra entidad o inexistente), `422 url_publica_no_configurada`.
  - `GET /api/secretaria/envios?pagina=` y `GET /api/secretaria/envios/{id}` — `SECRETARIA:VER`.
  - `POST /api/secretaria/envios/{id}/revocar`,
    `POST /api/secretaria/envios/{id}/destinatarios/{d}/revocar` y `…/{d}/reenviar` —
    `SECRETARIA:EDITAR`; `409 revocado` si ya lo estaba.
- **API pública** (`@SinSesion`, sin CSRF, con `Cache-Control: no-store` y `Referrer-Policy: no-referrer`):
  - `POST /api/enlaces/consultar` `{token}` → entidad (nombre, logotipo, tipo), saludo, mensaje,
    caducidad y elementos (orden, título, tipo, disponible).
  - `POST /api/enlaces/descargar` `{token, elemento}` → el fichero (`Content-Disposition: attachment`).
  - `404 enlace_no_disponible`, `429 demasiadas_peticiones`; token mal formado → el mismo `404`.
- **Frontend:** `/gestion/secretaria/envios` (lista), `/gestion/secretaria/envios/nuevo` (elegir actas
  aprobadas y documentos con buscador, destinatarios con el selector del tablón, asunto, mensaje,
  días; alcance antes de confirmar), `/gestion/secretaria/envios/:id` (registro, revocar, reenviar).
  Página pública `/enlace` fuera del layout, sin guardas de sesión. Entrada en el menú de Secretaría.
- **Auditoría:** `envio.crear`, `envio.revocar`, `envio.reenviar`, `envio.consultar`,
  `envio.descargar` y `envio.denegado` (límite superado), con ids y nunca correos ni tokens.

## Pruebas obligatorias
- **Acceso cruzado:** un usuario de la entidad A no ve, revoca ni reenvía envíos de B adivinando ids;
  no puede enviar un acta o un documento de B (`404`); un token de B solo abre elementos de B.
- **Autorización:** matriz perfil × endpoint automática (`PermisosPorEndpointIT`); con documentos sin
  `DOCUMENTOS:VER` → `403`.
- **Enlace:** inexistente, caducado (día siguiente en Madrid), revocado, reemplazado por reenvío, de
  hermano dado de baja y de entidad suspendida dan **la misma respuesta** (cuerpo idéntico); token mal
  formado igual. En BD solo está el hash (la prueba busca el token en claro en las tablas y no aparece).
- **Contenido:** el acta se sirve con la diligencia añadida después; el documento sirve la versión
  enviada aunque haya otra nueva; documento borrado → elemento no disponible.
- **Idempotencia:** el mismo `id` dos veces no duplica envío ni correos.
- **Límites:** la petición 31 por minuto desde una IP y la descarga 21 por minuto de un enlace → `429`.
- **Registro:** consultas y descargas suben contadores y aparecen en el detalle.
- Migración con Testcontainers (PostgreSQL 18). Frontend: servicio, formulario, registro y página
  pública (estados de carga, no disponible y error); e2e del flujo enviar → abrir enlace → descargar.

## Amenazas (STRIDE breve)
- **S (suplantación):** el token es la credencial: 256 bits, imposible de adivinar; personal por
  destinatario, así que un reenvío o la revocación afectan solo a esa persona.
- **T (manipulación):** la página pública es de solo lectura; el elemento se pide por su orden dentro
  del envío, nunca por id de fichero.
- **R (repudio):** creación, revocación, reenvío, consultas y descargas, auditados.
- **I (revelación):** respuesta única para todo enlace no válido (no se puede saber si existió); token
  en el fragmento de la URL, fuera de logs y `Referer`; solo hash en BD. El cuerpo del correo con el
  enlace queda en el outbox hasta la purga de 90 días, que nunca es antes de que caduque (máximo 90).
  La página no muestra datos personales salvo el nombre de pila del destinatario.
- **D (denegación):** límites por IP y por enlace en PostgreSQL; ≤ 10 elementos por envío.
- **E (elevación):** la ruta pública solo da acceso a los elementos de ese envío; la entidad se fija
  desde la fila del enlace y no desde la petición.

## Hecho cuando
- Secretaría envía un acta aprobada y un documento a una selección y cada hermano recibe su enlace.
- El hermano descarga sin iniciar sesión, y el registro muestra el envío y sus accesos.
- **Un enlace caducado o revocado devuelve la misma respuesta que uno inexistente.**
- Pruebas de autorización, acceso cruzado, caducidad, revocación, idempotencia y límites en verde; CI
  verde.
