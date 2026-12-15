# S15 · Ficha de hermano

**Épica:** E3 · **Depende de:** S06, S13, S14 · **Estado:** hecho

## Objetivo
Que Secretaría (o quien tenga `CENSO:EDITAR`) dé de alta, edite y consulte la ficha de cada hermano,
con los datos sensibles cifrados, y que pueda **dar acceso** a la aplicación a un hermano desde su
ficha (o vincular a una ficha a quien ya tiene acceso). Es el primer módulo con datos de negocio.

## Leer antes
ADR-0003, ADR-0004, ADR-0006 · ESPECIFICACION §8 y §10 · ARQUITECTURA «Flujo de acceso» y «Cifrado
en columna» · fichas S06, S13 y S14 · `CampoCifrado`, `HuellaBusqueda`, `InvitacionService`,
`UsuariosEntidadService`.

## Alcance
- Incluye:
  - **Alta y edición** de la ficha: número de hermano, nombre, primer y segundo apellido, DNI/NIE
    (opcional, letra validada), fecha de nacimiento (opcional), sexo (opcional), fecha de alta,
    correo, teléfono, dirección (vía, código postal, localidad, provincia), IBAN (opcional, validación
    ISO 13616 con dígitos de control) y observaciones.
  - **Número de hermano**: se propone el siguiente libre de la entidad y se puede cambiar; único por
    entidad (también con hermanos de baja, para no reutilizar números).
  - **Cifrado** (AES-GCM, S06) de DNI, IBAN, teléfono y dirección. DNI con huella HMAC para buscar y
    para impedir duplicados en la entidad.
  - **IBAN siempre enmascarado** al consultar (4 últimos, como en S10). Para cambiarlo se escribe
    entero de nuevo. Tesorería lo leerá en claro por servicio interno (E6), nunca por la API de censo.
  - **Listado** paginado y ordenado por número, con **búsqueda** por nombre/apellidos (sin tildes ni
    mayúsculas), por número exacto y por DNI exacto (por huella). Muestra si tiene acceso.
  - **Consulta de la ficha** con su estado de acceso (sin acceso / invitación pendiente / con acceso).
  - **Dar acceso desde la ficha**: invita al correo de la ficha con la mecánica de S13 (outbox,
    7 días, reenviar, anular) y `hermano_id` relleno; al aceptar, la membresía queda vinculada.
  - **Vincular / desvincular** una ficha con una persona que ya tiene acceso (pantalla Usuarios y
    ficha). Una ficha tiene como mucho un acceso activo en la entidad y un acceso como mucho una ficha.
  - **Auditoría** de alta, cambios (campos cambiados, nunca los valores sensibles), vínculos y de cada
    consulta de una ficha completa.
  - Pantallas «Censo» (listado) y «Ficha de hermano» (ver/editar) en Gestión, adaptables a móvil;
    textos en `es.json`; terminología por tipo de entidad.
- No incluye (va en otros *slices*):
  - Bajas, reingresos y antigüedad (S16). En S15 todo hermano nuevo está «activo» y no se borra
    ninguna ficha.
  - **Categoría de cuota**, pagador y mandato SEPA (S17): la categoría pasa a S17, que es donde se
    crean las categorías de la entidad.
  - Importación/exportación (S18), filtros avanzados (S19), portal del hermano (E4), supresión RGPD.

## Diseño
- Migración `V13__censo_hermano.sql`: tabla `hermano` (`entidad_id`, `numero` con único
  `(entidad_id, numero)`, nombre y apellidos en claro + `nombre_busqueda` normalizado con índice,
  columnas cifradas `dni`, `iban`, `telefono`, `direccion_*`, `dni_huella` con único parcial
  `(entidad_id, dni_huella)`, `fecha_alta`, `estado` = `ACTIVO`, auditoría de fechas). Claves foráneas
  `membresia.hermano_id` y `acceso_pendiente.hermano_id` → `hermano`, y único parcial de membresía
  activa por `(entidad_id, hermano_id)`.
- Paquete `censo`: `Hermano extends EntidadScoped`, `HermanoService` (siempre sobre la entidad activa;
  por `id` **y** `entidad_id`, 404 si es de otra). El vínculo con accesos se hace por servicio de
  `acceso` (ArchUnit: censo no toca tablas de acceso).
- API:
  - `GET /api/censo/hermanos?buscar=&pagina=` · `GET /api/censo/hermanos/{id}` → `CENSO:VER`.
  - `GET /api/censo/hermanos/siguiente-numero`, `POST /api/censo/hermanos`,
    `PUT /api/censo/hermanos/{id}` → `CENSO:EDITAR`.
  - `POST /api/censo/hermanos/{id}/acceso` (invitar, perfiles opcionales; «Hermano» por defecto),
    `PUT /api/censo/hermanos/{id}/acceso` (`{membresiaId}`, vincular) y `DELETE …/acceso`
    (desvincular) → `CENSO:EDITAR` en la anotación **y** `ACCESOS:EDITAR` comprobado en el servicio.
  - `GET /api/entidad/usuarios?sinFicha=true` para elegir a quién vincular (`ACCESOS:VER`).
- Errores: `404 no_encontrado`, `409 numero_duplicado`, `409 dni_duplicado`, `409 ficha_ya_vinculada`,
  `409 ya_tiene_acceso`, `422 validacion` (con `dni_invalido`, `iban_invalido`, `correo_obligatorio`
  para dar acceso), `403` por permiso.
- Concurrencia: alta con número propuesto → si otro lo ocupó a la vez, `409 numero_duplicado`
  (la restricción única manda).

## Pruebas obligatorias
- Migración (Testcontainers, PostgreSQL 18): DNI, IBAN, teléfono y dirección no aparecen en claro en
  la tabla; único de número y de DNI por entidad (en otra entidad sí se repiten).
- Validaciones: letra de DNI y NIE, IBAN español y extranjero (mod 97), campos obligatorios.
- Autorización: sin `CENSO:VER` no lista (403); con `VER` sin `EDITAR` no crea ni edita; dar acceso
  sin `ACCESOS:EDITAR` (403). `PermisosPorEndpointIT` cubre los endpoints nuevos.
- **Acceso cruzado:** el usuario de A no lista, consulta, edita, busca por DNI, da acceso ni vincula
  una ficha de B adivinando su id (404).
- Dar acceso: crea invitación con `hermano_id`; al aceptar, la membresía queda vinculada. Vincular
  dos accesos a la misma ficha → 409.
- La respuesta nunca trae el IBAN completo; la auditoría no guarda valores sensibles.
- Frontend: servicio y componentes (validación de DNI/IBAN en el formulario); e2e alta → edición →
  búsqueda → dar acceso; axe sin errores.

## Amenazas (STRIDE breve)
- **Divulgación:** acceso cruzado → filtro por entidad y 404; volcado de BD → cifrado en columna;
  IBAN por API → siempre enmascarado; enumeración de DNI → búsqueda solo con `CENSO:VER` y exacta.
- **Elevación:** dar acceso con perfil Administrador sin serlo → misma regla de S13.
- **Manipulación:** vincular a una ficha ajena → comprobación de entidad en ambos lados.
- **Repudio:** alta, cambios, consultas y vínculos auditados.

## Hecho cuando
DNI e IBAN no se leen en claro en la BD; el número de hermano es único por entidad; un hermano puede
recibir acceso desde su ficha y su membresía queda vinculada; acceso cruzado probado; CI verde.
