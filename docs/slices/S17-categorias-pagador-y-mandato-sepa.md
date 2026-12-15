# S17 · Categorías de cuota, pagador y mandato SEPA

**Épica:** E3 · **Depende de:** S15 (y S16, ya hecho) · **Estado:** hecho

## Objetivo
Dejar la ficha de hermano lista para cobrar: cada hermano tiene su **categoría de cuota**, puede tener
a otro hermano como **pagador** y quien paga con domiciliación tiene un **mandato SEPA** registrado.
Tesorería (E6) leerá estos datos para generar recibos y remesas sin pedir nada más.

## Leer antes
ESPECIFICACION §7 (pagador, remesas) y §8 · ARQUITECTURA §9 (recibo y remesa) · PREGUNTAS_2 §D.11 ·
ficha S15 (IBAN cifrado y enmascarado) · ficha S16 (baja) · `Hermano`, `HermanoService`,
`AltasBajasService` · S11 (`TiposActoService`, catálogos iniciales al crear la entidad) · S10
(`acreedor_sepa_id` en la entidad).

**Norma:** SEPA Core Direct Debit Scheme Rulebook del EPC, versión **2025 v1.0**, en vigor desde el
5-10-2025 (la consulta de cambios de 2026 entraría en vigor en octubre de 2027). Lo que usa este
*slice*: referencia única de mandato (UMR) de hasta 35 caracteres, única por acreedor; fecha de firma;
esquema CORE; el mandato **caduca a los 36 meses sin cobros**; un cambio de cuenta del deudor se
comunica como modificación del mandato en el siguiente cobro (lo resuelve S30). *Confirmar con el
banco de la primera entidad* los caracteres admitidos en la referencia (se usa el juego reducido
`A-Z 0-9 - / ? : ( ) . , ' +` sin espacios, que acepta cualquier banco español).

## Alcance
- Incluye:
  - **Categorías de cuota** por entidad (nombre, orden, activa, una «por defecto»).
    Iniciales al crear la entidad y para las existentes: *Adulto* (por defecto), *Menor*, *Jubilado*.
    Alta, edición, reordenación, desactivación (no se ofrece en fichas nuevas) y borrado solo si
    ningún hermano la usa. Sin importes: llegan con S27.
  - **Categoría en la ficha**: obligatoria; en el alta se propone la de por defecto. Los hermanos
    existentes reciben la de por defecto en la migración. Filtro por categoría en el censo.
  - **Pagador**: otro hermano **activo** de la misma entidad. Sin ciclos y sin cadenas: un pagador
    paga por sí mismo (ver D-S17-1). La ficha del pagador muestra «Paga las cuotas de: …».
  - **Baja de un pagador**: el diálogo de baja (S16) lista los hermanos que dependen de él; al
    confirmar, dejan de tener pagador y vuelven a pagarse ellos (D-S17-2). Queda auditado.
  - **Mandato SEPA** del titular de la cuenta (quien paga por sí mismo y tiene IBAN): referencia
    (sugerida y editable, única en la entidad), fecha de firma (no futura), tipo `CORE`, estado
    `VIGENTE` / `CANCELADO` / `CADUCADO`, fecha del último cobro (la rellenará S30) y observación.
    Un solo mandato vigente por hermano; los anteriores se conservan como historial.
  - **Avisos en la ficha**, sin bloquear el guardado: «tiene IBAN pero no mandato», «su pagador no
    tiene cuenta o mandato», «el IBAN cambió después de firmar el mandato» (se avisará al banco en el
    próximo cobro), «no lleva cobros desde hace más de 36 meses». («Mandato sin IBAN» no puede darse:
    quitar el IBAN cancela el mandato.)
  - Quitar el IBAN o dar de baja a un hermano **no** borra su mandato: lo cancela con motivo.
  - **Auditoría** de categorías, cambios de categoría y pagador, y alta/cancelación de mandatos
    (sin IBAN en claro).
  - Pantallas: «Categorías de cuota» desde el censo (`/gestion/censo/categorias`); en la ficha, sección «Cuota y pago» con
    categoría, pagador (buscador de hermanos activos), IBAN y mandato; avisos accesibles. Textos en
    `es.json`, terminología por tipo, móvil primero.
- No incluye:
  - Importes, periodicidad y recibos (S27), remesas y FRST/RCUR (S30), devoluciones (S31).
  - Paso automático de categoría por edad (p. ej. de *Menor* a *Adulto* a los 18): se valorará en S27.
  - Firma electrónica del mandato o PDF del mandato para firmar (se puede pedir más adelante).
  - Portal del hermano (S20 mostrará pagador y mandato propios).

## Diseño
- Migración `V15__categorias_pagador_mandato.sql`:
  - `categoria_cuota` (`id`, `entidad_id`, `nombre` VARCHAR(100), `orden`, `activa`, `por_defecto`,
    `actualizado`); `CHECK` por defecto ⇒ activa. Único `(entidad_id, lower(nombre))`; único parcial: una
    por defecto por entidad; `UNIQUE (entidad_id, id)` para FK compuestas. Relleno de las tres
    iniciales en cada entidad existente.
  - `hermano.categoria_cuota_id UUID NOT NULL` (relleno = la por defecto), FK compuesta
    `(entidad_id, categoria_cuota_id)` → `categoria_cuota`. Índice `(entidad_id, categoria_cuota_id)`.
  - `hermano.pagador_id UUID NULL`, FK compuesta `(entidad_id, pagador_id)` → `hermano`,
    `CHECK (pagador_id <> id)`. Índice `(entidad_id, pagador_id)`.
  - `mandato_sepa` (`id`, `entidad_id`, `hermano_id`, `referencia` VARCHAR(35), `fecha_firma`,
    `tipo` = `CORE`, `estado`, `iban_huella_firma`, `fecha_ultimo_cobro`, `fecha_cancelacion`,
    `motivo_cancelacion`, `observacion`, auditoría, `version`). FK compuesta → `hermano`. Único
    `(entidad_id, referencia)`; único parcial: un `VIGENTE` por hermano. `CHECK` de estado, tipo y
    formato de referencia.
- Reglas (en `censo`, clase pura `ReglasPagador` probada sin BD): el pagador es otro hermano activo
  de la misma entidad y no tiene pagador; quien es pagador de alguien no puede tener pagador. Con eso
  no hay ciclos ni cadenas. Se comprueba con bloqueo de las dos fichas (`SELECT … FOR UPDATE` en orden
  de id) para que dos asignaciones simultáneas no formen un ciclo.
- Referencia sugerida: `H<número de hermano con 6 cifras>-<n.º de mandato con 2>`, p. ej. `H000123-01`
  (la primera libre en la entidad); editable. El cambio de cuenta se detecta comparando la huella HMAC
  del IBAN actual con la guardada al registrar el mandato (`iban_huella_firma`).
- Categorías iniciales al dar de alta una entidad: `CategoriasCuotaService.crearIniciales()`, llamado
  igual que los actos iniciales de S11.
- API (todo sobre la entidad activa, por `id` **y** `entidad_id`, 404 si es de otra):
  - `GET /api/censo/categorias` → `CENSO:VER` (crea las iniciales si la entidad no tiene). `POST`,
    `PUT /{id}`, `PUT /{id}/activa`, `PUT /{id}/por-defecto`, `DELETE /{id}`,
    `PUT /api/censo/categorias/orden` → `CENSO:EDITAR` (D-S17-3).
  - `GET/POST/PUT /api/censo/hermanos…` amplían con `categoriaId` y `pagadorId`; la ficha trae
    `pagador` (número y nombre), `dependientes` y `avisosCobro`. `GET /api/censo/hermanos?categoria=`.
  - Los dependientes vienen en la ficha (`dependientes`): el diálogo de baja los usa sin otra llamada.
  - `GET /api/censo/hermanos/{id}/mandatos` → `CENSO:VER`; `POST …/{id}/mandatos`,
    `PUT …/{id}/mandatos/{mandatoId}` (solo referencia, fecha y observación de uno vigente sin cobros),
    `POST …/{id}/mandatos/{mandatoId}/cancelacion` → `CENSO:EDITAR`.
  - `GET /api/censo/hermanos/{id}/mandatos/referencia-sugerida` → `CENSO:EDITAR`.
- Errores: `404 no_encontrado`, `409 en_uso` (categoría con hermanos), `409 nombre_repetido`,
  `409 referencia_duplicada`, `409 mandato_vigente_existe`, `409 conflicto` (mandato ya no
  corregible o no vigente), `422 validacion` en `pagadorId` (él mismo, de baja, con pagador, paga a
  otros, de otra entidad), `categoriaId` (desactivada o de otra entidad), `referencia`, `fechaFirma`,
  `iban` (sin cuenta), `activa`/`porDefecto` (la de por defecto), `403` por permiso.
- Frontend: lista de catálogo reutilizada (`lista-catalogo`) para categorías; sección «Cuota y pago» en
  `ficha-hermano` con buscador de pagador (solo activos sin pagador), diálogo de mandato e historial;
  el diálogo de baja muestra dependientes.

## Pruebas obligatorias
- Migración (Testcontainers, PostgreSQL 18): las entidades existentes tienen sus tres categorías y
  todos los hermanos la de por defecto; FK de categoría, pagador o mandato hacia otra entidad falla;
  un solo mandato vigente y una sola categoría por defecto.
- `ReglasPagador` (unitaria): sí mismo, ciclo de dos, cadena de tres, pagador de baja, pagador que ya
  es pagado, quien ya paga a otros intenta tener pagador.
- Concurrencia: A→B y B→A a la vez acaban con una sola asignación (la otra 422).
- Baja de un pagador: los dependientes quedan sin pagador y la auditoría lo recoge.
- Mandato: referencia duplicada en la entidad (409) y la misma en otra entidad (válida); formato;
  fecha futura; segundo vigente (409); cancelar al quitar el IBAN y al dar de baja; aviso de cambio
  de IBAN tras la firma; aviso de 36 meses (con reloj fijo).
- Categorías: no se borra una en uso (409), una inactiva no se asigna (422), siempre hay una por
  defecto.
- Autorización: con `CENSO:VER` sin `EDITAR` no se crean categorías, pagadores ni mandatos (403).
  `PermisosPorEndpointIT` cubre los endpoints nuevos.
- **Acceso cruzado:** el usuario de A no puede asignar como pagador ni como categoría ids de B, ni
  ver, crear o cancelar mandatos de hermanos de B adivinando ids (404); la referencia sugerida no
  revela datos de B.
- Privacidad: ni el IBAN ni la referencia completa salen en logs; la auditoría guarda la huella.
- Frontend: servicio, sección «Cuota y pago», buscador de pagador y diálogo de mandato; e2e crear
  categoría → asignar → poner pagador → registrar mandato → baja del pagador avisa; axe sin errores.

## Amenazas (STRIDE breve)
- **Manipulación:** cargar cuotas a la cuenta de otro hermano poniéndolo de pagador → solo
  `CENSO:EDITAR`, auditado con antes y después; el pagador ve en su ficha (y en el portal, S20)
  por quién paga.
- **Divulgación:** acceso cruzado → filtro por entidad, FK compuestas y 404; el IBAN sigue
  enmascarado y cifrado.
- **Denegación:** ciclos que colgarían la generación de recibos → imposibles por regla y bloqueo.
- **Repudio:** alta y cancelación de mandatos con autor, fecha y motivo.

## Decisiones (confirmadas por el responsable el 2026-12-15)
- **D-S17-1 · Sin cadenas de pagadores:** el pagador tiene que pagarse a sí mismo (no puede tener a
  su vez pagador). Así no hay ciclos y el cargo va siempre a la cuenta de quien firma el mandato.
  Alternativa: permitir cadenas y cobrar al último de la cadena.
- **D-S17-2 · Baja de un pagador:** el diálogo avisa de quiénes dependen de él y, al confirmar, esos
  hermanos vuelven a pagarse ellos. Alternativa: impedir la baja hasta reasignarlos.
- **D-S17-3 · Permiso de las categorías:** se gestionan con `CENSO:EDITAR` (son datos del censo);
  los importes de S27 irán con `TESORERIA:EDITAR`.
- **D-S17-4 · Categorías iniciales:** Adulto (por defecto), Menor y Jubilado, editables.

## Hecho cuando
No se puede crear un ciclo de pagadores; dar de baja a un pagador avisa de los hermanos que dependen
de él; cada hermano tiene categoría; un hermano con IBAN puede tener un único mandato vigente con
referencia única en su entidad; acceso cruzado probado; CI verde.
