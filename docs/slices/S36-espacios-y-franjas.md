# S36 · Espacios y franjas

**Épica:** E8 · **Depende de:** S10 (módulos opcionales y terminología de la sede), S12/S14 (permisos),
S22 (calendario, que usará S37) · **Estado:** hecho

## Objetivo
Que la entidad que active **Reservas** defina **qué se puede reservar** (el cuartel o la casa hermandad
entera, o salas concretas), **en qué franjas** (día completo, medio día o por horas), **cuánto cuesta**
(si cuesta algo) y **con qué normas de uso**. Es la base sobre la que S37 montará la solicitud y la
aprobación de reservas.

## Leer antes
ESPECIFICACION §9 (Reservas) · PREGUNTAS_2 §15–17 · ARQUITECTURA «Módulos opcionales (S10)» (la API de
`/api/reservas/**` da 404 con el módulo apagado, antes de mirar permisos) · S12 (matriz: Administrador y
Presidencia ven Reservas; Secretaría la ve; el resto, nada) · S34 (patrón de catálogo con JdbcClient,
versión optimista y archivo).

## Alcance
- Incluye:
  - **Espacios** (`/gestion/reservas`): nombre (≤100, obligatorio, no se repite en la entidad sin
    distinguir mayúsculas), descripción breve (≤500), **aforo** opcional (1–10.000 personas), **normas de
    uso** en texto llano con saltos de línea (≤4.000; sin HTML), **antelación mínima** para pedir (0–90
    días, por defecto 2) y **antelación máxima** (1–730 días, por defecto 180; mayor o igual que la
    mínima). Un espacio se **archiva** (deja de ofrecerse) y se **recupera**; mientras no tenga reservas
    (llegan en S37) también se **borra**. Máximo 50 espacios por entidad.
  - Si la entidad aún no tiene espacios, el formulario de alta propone como nombre el de su sede
    («Cuartel» o «Casa hermandad», según el tipo).
  - **Franjas** de cada espacio (detalle `/gestion/reservas/espacios/:id`): nombre (≤60, no se repite en
    el espacio), **tipo**, **días de la semana** en que se ofrece (al menos uno; por defecto todos) y
    **coste** opcional en euros (`NUMERIC(12,2)`, 0,01–99.999,99; vacío = gratis):
    - `DIA_COMPLETO`: el día entero, sin horas.
    - `MEDIO_DIA`: de una hora a otra (por ejemplo «Mañana» 9:00–14:00 o «Tarde» 16:00–21:00).
    - `HORAS`: ventana horaria (por ejemplo 10:00–22:00) en la que se reserva por horas enteras, con
      **duración mínima y máxima** en horas (1–24; la máxima cabe en la ventana). El coste es **por hora**.
    - Las horas van en tramos de 15 minutos y la de fin es posterior a la de inicio (sin cruzar la
      medianoche). Máximo 20 franjas por espacio.
  - Al dar de alta un espacio se crea sola la franja **«Día completo»**, todos los días y sin coste (se
    puede cambiar o borrar).
  - Las franjas se editan y se borran (en S37, una franja con reservas no se podrá borrar).
  - Auditoría de altas, cambios, archivos y borrados. Concurrencia con versión optimista (409 `conflicto`).
- No incluye:
  - Solicitudes, aprobación, solapes, recibos y «ocupado» en el calendario (S37).
  - Pantalla del portal del hermano: los espacios, sus franjas, costes y normas se le enseñan al pedir
    una reserva (S37).
  - Fianzas, descuentos por categoría o precios distintos según el día, y fechas bloqueadas (si hacen
    falta, en una versión posterior).

## Diseño

### Migración `V31__espacios_y_franjas.sql`
- `espacio` (`id`, `entidad_id`, `nombre`, `descripcion`, `aforo`, `normas`, `antelacion_min_dias`,
  `antelacion_max_dias`, `archivado`, `version`, `creado`), con único `(entidad_id, lower(nombre))`, único
  `(entidad_id, id)` y `CHECK` de rangos.
- `franja_espacio` (`id`, `entidad_id`, `espacio_id`, `nombre`, `tipo`, `hora_inicio`, `hora_fin`,
  `duracion_min_horas`, `duracion_max_horas`, `dias_semana` —máscara 1..127, lunes = 1—, `coste`,
  `version`, `creado`), FK compuesta `(entidad_id, espacio_id)` con borrado en cascada, único
  `(espacio_id, lower(nombre))` y `CHECK` coherentes con el tipo (sin horas en día completo; horas en los
  otros; duraciones solo en `HORAS`; coste > 0).

### API (módulo `reservas`, todo bajo `/api/reservas`, 404 si el módulo está apagado)
| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /espacios?archivados=` | `RESERVAS:VER` | — |
| `GET /espacios/{id}` (con franjas) | `RESERVAS:VER` | 404 |
| `POST /espacios` | `RESERVAS:EDITAR` | 409 `nombre_repetido`, 409 `limite_alcanzado`, 422 |
| `PUT /espacios/{id}` (con `version`) | `RESERVAS:EDITAR` | 404, 409 `conflicto`/`nombre_repetido`, 422 |
| `POST /espacios/{id}/archivar` · `/recuperar` | `RESERVAS:EDITAR` | 404 |
| `DELETE /espacios/{id}` | `RESERVAS:EDITAR` | 404 (S37: 409 `en_uso`) |
| `POST /espacios/{id}/franjas` | `RESERVAS:EDITAR` | 404, 409 `nombre_repetido`/`limite_alcanzado`, 422 |
| `PUT /espacios/{id}/franjas/{franja}` (con `version`) | `RESERVAS:EDITAR` | 404, 409, 422 |
| `DELETE /espacios/{id}/franjas/{franja}` | `RESERVAS:EDITAR` | 404 (S37: 409 `en_uso`) |

La entidad sale siempre de la sesión; un espacio o franja de otra entidad da 404, igual que uno que no
existe. Una franja se busca siempre dentro de su espacio y su entidad.

### Frontend
- `/gestion/reservas` (guarda de módulo y `RESERVAS:VER`): lista de espacios con aforo, número de franjas
  y estado; alta con el formulario de datos; ver archivados.
- `/gestion/reservas/espacios/:id`: datos del espacio (edición), normas (con saltos de línea), franjas con
  su horario, días y coste («Gratis», «12,00 €», «5,00 € por hora»), alta y edición en línea, borrado con
  confirmación, archivar/recuperar y borrar el espacio con confirmación.
- Sin `RESERVAS:EDITAR` todo se ve pero no aparecen los botones. Textos en `es.json`.

## Pruebas obligatorias
- **Autorización:** sin permiso 403; con `VER` lista y detalle, pero no escribe; con `EDITAR`, todo.
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- **Módulo apagado:** 404 en `/api/reservas/**` aun con permiso.
- **Acceso cruzado:** B no ve, edita, archiva ni borra espacios ni franjas de A, ni usando el id de un
  espacio suyo con una franja de A.
- **Validaciones:** nombre repetido (mayúsculas), rangos de antelación y aforo, coherencia de tipo y horas,
  tramos de 15 minutos, duración máxima que no cabe en la ventana, días vacíos, coste fuera de rango,
  límites de 50 espacios y 20 franjas, versión desfasada (409).
- **Migración** (Testcontainers con PostgreSQL 18) y franja inicial «Día completo».
- **Frontend:** servicio, lista y detalle (estados vacío/carga/error, sin botones con solo `VER`).

## Amenazas (STRIDE breve)
- **Acceso cruzado / IDOR:** filtro por `entidad_id` en cada consulta, FK compuesta y franja buscada dentro
  de su espacio; mismo 404 para lo ajeno y lo inexistente.
- **Elevación:** cada endpoint declara `@RequierePermiso`; el módulo apagado corta antes.
- **Manipulación:** versión optimista; las normas son texto llano y Angular lo escapa (sin `innerHTML`).
- **Abuso:** límites de espacios, franjas y longitudes.
- **Repudio:** auditoría de cada cambio (sin datos personales: no los hay en este *slice*).

## Decisiones por defecto (a confirmar)
1. Coste **por franja** (en `HORAS`, por hora), no por espacio.
2. Antelación mínima y máxima por espacio (2 y 180 días por defecto); S37 la aplicará al pedir.
3. Al crear un espacio se crea la franja «Día completo», todos los días y gratis.
4. Normas en texto llano (sin formato); aforo opcional e informativo.
5. Pendiente para S37: la especificación dice que aprueba Secretaría, pero la matriz inicial (S12) le da
   solo `VER` en Reservas. Se propondrá allí darle `EDITAR` o dejarlo en manos del Administrador.

## Hecho cuando
- Con Reservas activado, un Administrador crea «Cuartel» con normas y franjas «Mañana» (9–14, 20 €),
  «Tarde» (16–21, 20 €) y «Por horas» (10–22, de 1 a 4 horas, 5 €/h), y las ve en el detalle.
- Con Reservas apagado, la API da 404 y el menú no lo muestra.
- Las pruebas de autorización, acceso cruzado y validaciones están en verde.
