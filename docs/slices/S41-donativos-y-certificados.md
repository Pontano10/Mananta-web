# S41 · Donativos y certificados

**Épica:** E10 · **Depende de:** S33 (libro de ingresos y gastos), S10 (módulos opcionales), S12/S14 (permisos),
S15 (ficha de hermano) · **Estado:** hecho

## Objetivo
Que la entidad que active **Donativos** lleve el registro de quién le dona y cuánto (hermanos o terceros, con
NIF), que cada donativo en dinero entre solo en el libro de tesorería y que, al terminar el año, pueda sacar el
**certificado anual** de cada donante en PDF (uno a uno o todos en un ZIP). Deja guardados los datos que pedirá
el **modelo 182** (S42).

## Leer antes
ESPECIFICACION §(Donativos) · PREGUNTAS_2 §10 · ARQUITECTURA «Módulos opcionales (S10)» (404 con el módulo
apagado, antes de los permisos) · S12 (matriz: Tesorería edita Donativos; Presidencia lo ve) · S33 (apuntes
automáticos del libro, ejercicio abierto, rectificaciones) · S34 (patrón con JdbcClient, NIF cifrado con huella).

## Normativa
- **Ley 49/2002, art. 24** (certificado): NIF y datos del donante y de la entidad; mención expresa de que la
  entidad está incluida en las del art. 16; fecha e importe de cada donativo dinerario; documento que acredite
  la entrega en los donativos en especie; mención expresa del carácter **irrevocable** de la donación.
- **Art. 16 y disposición adicional 9.ª** de la Ley 49/2002: la Iglesia Católica y sus entidades (las cofradías
  y hermandades erigidas canónicamente) están incluidas. Una asociación cultural **solo** lo está si es de
  utilidad pública y se acoge al régimen fiscal especial. Por eso el certificado sale según el régimen que elija
  la entidad (ver Diseño) y, si no está acogida, sale un **justificante** sin mención fiscal.
- El certificado es por **año natural** (el IRPF y el modelo 182 van por año natural), no por el ejercicio
  contable de la entidad.
- **A confirmar con la gestoría de cada entidad** (no lo puede decidir la aplicación): si la entidad está
  acogida y qué régimen le corresponde.

## Alcance
- Incluye:
  - **Donantes** (`/gestion/donativos/donantes`): persona física (nombre y dos apellidos) o jurídica (razón
    social), **NIF obligatorio** (DNI, NIE o CIF válido; no se repite en la entidad: huella), domicilio, código
    postal (5 cifras; la provincia del modelo 182 sale de sus dos primeras), localidad, correo y nota. Se crean a
    mano o **desde un hermano** (se copian nombre, apellidos, DNI y domicilio de su ficha; un hermano es donante
    una sola vez). Se archivan y se recuperan; no se borran si tienen donativos. NIF y domicilio cifrados.
  - **Donativos** (`/gestion/donativos`): donante, fecha, tipo **dinerario** (importe y medio: efectivo o
    transferencia) o **en especie** (descripción del bien, valoración y documento que acredita la entrega),
    concepto opcional. Lista por año y donante con total.
  - Cada donativo dinerario hace un **apunte automático de ingreso** en el libro (origen `DONATIVO`, categoría de
    sistema «Donativos», cuenta de caja o banco según el medio), salvo que se marque «ya está en el libro» (para
    registrar donativos antiguos ya apuntados a mano). Exige el ejercicio de la fecha abierto.
  - Un donativo no se edita: se **anula** con motivo (queda visible y fuera del certificado) y, si tenía apunte,
    se rectifica en el libro con un ingreso negativo, como los pagos de facturas.
  - **Certificados** (`/gestion/donativos/certificados`): resumen del año (donantes con número de donativos y
    total) y descarga del certificado PDF de un donante o de todos en un ZIP. Cada descarga se audita.
  - **Configuración del certificado** (en la misma pantalla, con `DONATIVOS:EDITAR`): régimen de la entidad,
    destino de los donativos (texto, por defecto «sus fines propios»), localidad de firma y nombre y cargo de
    quien firma. Sin configurar, el certificado no se genera (`422 configuracion_incompleta`).
- No incluye:
  - Fichero del modelo 182, recurrencia y porcentajes de deducción (S42).
  - Envío del certificado por correo o enlace seguro, y verlo en el portal del hermano (más adelante).
  - Donativos periódicos domiciliados por remesa.

## Diseño

### Migración `V38__donativos.sql`
- `donante` (`id`, `entidad_id`, `hermano_id` opcional, `naturaleza` FISICA/JURIDICA, `nombre`, `apellido1`,
  `apellido2`, `nif_cifrado`, `nif_huella`, `domicilio_cifrado`, `codigo_postal`, `localidad`, `correo`, `nota`,
  `archivado`, `version`, `creado`), únicos `(entidad_id, nif_huella)` y `(entidad_id, hermano_id)`, FK compuesta
  al hermano.
- `donativo` (`id`, `entidad_id`, `donante_id`, `fecha`, `tipo` DINERARIO/ESPECIE, `importe`, `medio`,
  `descripcion`, `documento`, `concepto`, `estado` VIGENTE/ANULADO, `anulado`, `anulado_por`, `motivo`,
  `creado`, `creado_por`), FK compuesta al donante, `CHECK` según tipo y estado, índice `(entidad_id, fecha)`.
- `donativos_configuracion` (una fila por entidad): `regimen`, `destino`, `localidad_firma`, `firmante_nombre`,
  `firmante_cargo`, `version`.
- `movimiento`: columna `donativo_id`, origen `DONATIVO` (ingreso) y su `RECTIFICACION`, con índices únicos de
  idempotencia; categoría de sistema `DONATIVOS` (adopta la categoría inicial «Donativos» si ya existe).

### Regímenes
| Valor | Texto del certificado |
|---|---|
| `IGLESIA_CATOLICA` | Entidad de la Iglesia Católica incluida en el art. 16 de la Ley 49/2002 (DA 9.ª). |
| `LEY_49_2002` | Entidad sin fines lucrativos acogida al régimen fiscal especial e incluida en el art. 16. |
| `NO_ACOGIDA` | Sin mención fiscal: el documento se titula «Justificante de donativos». |

### API (módulo `donativos`, todo bajo `/api/donativos`, 404 con el módulo apagado)
| Método y ruta | Permiso | Errores |
|---|---|---|
| `GET /donantes?texto=&archivados=&pagina=` | `DONATIVOS:VER` | — |
| `GET /donantes/{id}` | `DONATIVOS:VER` | 404 |
| `POST /donantes` · `PUT /donantes/{id}` (con `version`) | `DONATIVOS:EDITAR` | 404, 409 `nif_repetido`/`conflicto`, 422 |
| `POST /donantes/desde-hermano/{hermanoId}` | `DONATIVOS:EDITAR` | 404, 409 `ya_es_donante`/`nif_repetido`, 422 `sin_dni` |
| `POST /donantes/{id}/archivar` · `/recuperar` | `DONATIVOS:EDITAR` | 404 |
| `DELETE /donantes/{id}` | `DONATIVOS:EDITAR` | 404, 409 `en_uso` |
| `GET /hermanos?buscar=` | `DONATIVOS:EDITAR` | — (número y nombre, como mucho 20) |
| `GET /donativos?anio=&donante=&pagina=` | `DONATIVOS:VER` | — |
| `POST /donativos` | `DONATIVOS:EDITAR` | 422, 409 `ejercicio_cerrado`, 422 `cuenta_no_valida` |
| `POST /donativos/{id}/anular` (motivo) | `DONATIVOS:EDITAR` | 404, 409 `donativo_anulado`/`ejercicio_cerrado` |
| `GET /certificados?anio=` | `DONATIVOS:VER` | — |
| `GET /certificados/{anio}/donantes/{id}` (PDF) | `DONATIVOS:VER` | 404, 422 `configuracion_incompleta`, 429 |
| `GET /certificados/{anio}/zip` | `DONATIVOS:VER` | 422, 429 |
| `GET` · `PUT /configuracion` | `VER` · `EDITAR` | 409 `conflicto`, 422 |

La entidad sale siempre de la sesión; un donante o donativo de otra entidad da 404, igual que uno que no existe.

### Frontend
- `/gestion/donativos` (guarda de módulo): pestañas **Donativos**, **Donantes** y **Certificados**. Alta de
  donativo con buscador de donante, tipo, medio y casilla «ya está en el libro»; anulación con motivo y
  confirmación. Donantes con alta manual o desde un hermano (buscador por número o nombre). Certificados con
  selector de año, configuración y descargas. Sin `EDITAR` no hay botones de cambio. Textos en `es.json`.

## Pruebas obligatorias
- **Autorización:** sin permiso 403; con `VER` lee y descarga, no escribe; con `EDITAR`, todo
  (`PermisosPorEndpointIT`).
- **Módulo apagado:** 404 en `/api/donativos/**`.
- **Acceso cruzado:** B no ve, edita, archiva ni anula donantes o donativos de A, ni saca su certificado, ni crea
  un donante desde un hermano de A, ni registra un donativo a un donante de A.
- **Validaciones:** NIF inválido o repetido, naturaleza y apellidos, CP, tipo y campos, importe, fecha futura,
  versión desfasada.
- **Libro:** apunte en la cuenta del medio y categoría de sistema; «ya está en el libro» no apunta; anular
  rectifica una sola vez; ejercicio cerrado da 409.
- **Certificado:** PDF con NIF, total, mención del régimen e irrevocabilidad; anulados fuera; justificante sin
  mención fiscal en `NO_ACOGIDA`; ZIP con un PDF por donante; sin configuración, 422.
- **Migración** (Testcontainers, PostgreSQL 18).
- **Frontend:** servicio y páginas (estados vacío/carga/error, sin botones con solo `VER`).

## Amenazas (STRIDE breve)
- **Acceso cruzado / IDOR:** filtro por `entidad_id` en cada consulta y FK compuestas; mismo 404.
- **Divulgación:** NIF y domicilio cifrados; listas con NIF enmascarado salvo en el detalle; sin NIF ni domicilio
  en la auditoría ni en los logs; descargas limitadas (10/min) y auditadas.
- **Manipulación:** donativos sin edición (anular y volver a registrar), rectificación idempotente en el libro.
- **Repudio:** auditoría de altas, cambios, anulaciones y descargas.
- **Abuso:** paginación, ZIP limitado a 2.000 donantes.

## Decisiones por defecto (confirmadas el 2026-12-22)
1. NIF obligatorio en todo donante (lo piden el certificado y el modelo 182).
2. Datos del hermano **copiados** al crear el donante (editables); no se sincronizan después.
3. Donativo dinerario → apunte automático en el libro, salvo «ya está en el libro».
4. Sin edición de donativos: anular con motivo y volver a registrar.
5. Certificado por año natural; régimen elegido por la entidad; `NO_ACOGIDA` = justificante sin mención fiscal.

## Hecho cuando
- Con Donativos activado, Tesorería da de alta un donante tercero y otro desde un hermano, registra un donativo
  en efectivo (aparece en el libro), otro en especie, anula uno (se rectifica) y descarga el certificado del año.
- Con Donativos apagado, la API da 404 y el menú no lo muestra.
- Las pruebas de autorización, acceso cruzado, libro y certificado están en verde.
